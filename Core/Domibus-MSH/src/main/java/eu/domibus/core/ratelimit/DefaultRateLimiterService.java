package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitAcquisitionTimeoutException;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitAcquisitionBudget;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimiterService;

import java.time.Clock;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.api.ratelimit.RateLimitValidation.requirePositive;

/** Synchronous admission with one tracked asynchronous refill per local key. */
public class DefaultRateLimiterService implements RateLimiterService {
    protected final RateLimiterStorage storage;
    protected final Clock clock;
    protected final long acquireTimeoutMillis;
    private final ConcurrentMap<String, KeyState> keys = new ConcurrentHashMap<>();

    public DefaultRateLimiterService(RateLimiterStorage storage, Clock clock, long acquireTimeoutMillis) {
        this.storage = requireNotNull(storage, "storage");
        this.clock = requireNotNull(clock, "clock");
        new RateLimitAcquisitionBudget(acquireTimeoutMillis);
        this.acquireTimeoutMillis = acquireTimeoutMillis;
    }

    @Override
    public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration) {
        return tryConsume(key, configuration, 1L);
    }

    @Override
    public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost) {
        return tryConsume(key, configuration, requestCost, new RateLimitAcquisitionBudget(acquireTimeoutMillis));
    }

    /**
     * Attempts to consume the full request cost, sharing the supplied acquisition deadline with
     * the other rules in the caller's evaluation.
     * <p>
     * Within this service instance, callers for the same complete storage key share one local
     * lease and at most one pending acquisition. The per-key monitor protects consumption and
     * acquisition registration. Storage submission and waiting happen outside that monitor,
     * allowing other callers to join the pending acquisition and other keys to progress independently.
     * <p>
     * The acquisition completion handler publishes a valid grant once, with its original expiry.
     * Each waiting caller must then recheck the shared balance and consume its own cost before
     * being accepted. Timeout or interruption ends only that caller's wait; the acquisition remains
     * tracked, and a valid late grant can serve subsequent callers without consuming local units
     * on behalf of a caller that has already returned.
     * <p>
     * This method returns confirmed quota decisions and propagates failures. The configured
     * per-rule ALLOW or REJECT policy is applied by {@link ConfiguredRateLimiterService}.
     *
     * @param key resolved domain, direction and matching values identifying the quota
     * @param configuration the current rule settings, including storage-key identity and allowance
     * @param requestCost positive number of units that must be consumed in full
     * @param budget the existing monotonic deadline for this evaluation; never restarted here
     * @return acceptance after consuming the full cost, quota exhaustion with a retry estimate,
     *         or an oversized-cost rejection without a retry estimate
     * @throws DomibusRateLimitException if required arguments are missing or the cost is not positive
     * @throws eu.domibus.api.ratelimit.DomibusRateLimitStorageException if a recognized storage failure prevents acquisition
     * @throws DomibusRateLimitAcquisitionTimeoutException if acquisition waiting exhausts the remaining budget
     * @throws DomibusRateLimitCancellationException if the caller is interrupted or the acquisition is cancelled
     */
    @Override
    public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost,
                                        RateLimitAcquisitionBudget budget) {
        requireNotNull(key, "key");
        requireNotNull(configuration, "configuration");
        requirePositive(requestCost, "requestCost");
        requireNotNull(budget, "budget");
        checkInterrupted();
        final String storageKey = key.toStorageKey(configuration);
        // Reuse one coordinator for this complete key; different keys have different monitors.
        final KeyState state = keys.computeIfAbsent(storageKey, ignored -> new KeyState());
        // This is the latest batch acquired by this caller, not its cost or a copy for each waiter.
        long grantedToCaller = 0;
        // The loop ends by returning ACCEPTED after full consumption, COST_EXCEEDS_LIMIT
        // for an oversized request, or QUOTA_EXHAUSTED for a denial matching this cost and limit.
        // Timeout, interruption/cancellation, and acquisition failures exit by throwing.
        // A grant or a denial for different requirements leads to another iteration to recheck
        // the shared balance and, if needed, acquire again using the same remaining budget.
        while (true) {
            final PendingAcquisition pending;
            final boolean owner;
            synchronized (state) {
                checkInterrupted();
                long nowMillis = clock.millis();
                // Recheck and debit under the same lock used to publish grants and register refills.
                // Valid local units remain usable even when the caller has no time left to wait.
                if (state.lease != null && state.lease.tryConsume(requestCost, nowMillis)) {
                    return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), grantedToCaller,
                            state.lease.getRemainingUnits());
                }
                // Earlier grants are honored after a numeric limit reduction. Apply the current
                // allowance only after the existing lease failed to cover the whole request.
                if (requestCost > configuration.getLimit()) {
                    return RateLimitDecision.costExceedsLimit(storageKey, configuration.getRuleId(), requestCost,
                            configuration.getLimit());
                }
                if (state.pending == null) {
                    // Do not start another storage operation after the evaluation's deadline.
                    if (budget.remainingNanos() == 0) {
                        throw new DomibusRateLimitAcquisitionTimeoutException(storageKey);
                    }
                    // The current implementation keeps one lease: an expired or insufficient
                    // balance is discarded here. Combining partial balances is still pending.
                    state.lease = null;
                    pending = new PendingAcquisition(requestCost, nowMillis, configuration.getLimit());
                    // Register ownership before releasing the lock so no other caller can
                    // submit a second acquisition while this one is being started.
                    state.pending = pending;
                    owner = true;
                } else {
                    // Join the existing operation; its grant will become one shared balance.
                    pending = state.pending;
                    owner = false;
                }
            }
            // Submit and wait outside the monitor. Only the registered owner submits, and
            // completion publication belongs to the coordinator rather than to a waiting caller.
            if (owner) {
                submit(state, pending, storageKey, configuration);
            }
            // Reuse the remaining evaluation budget. A timeout or interruption does not cancel
            // this operation or clear state.pending; only actual completion releases ownership.
            await(pending, budget, storageKey);
            checkInterrupted();
            if (pending.failure != null) {
                throwFailure(pending.failure);
            }
            if (!pending.result.isGranted()) {
                // A denial and its retry estimate belong to this exact minimum and allowance.
                // A different cost or changed limit requires reevaluation on the next loop.
                if (requestCost == pending.minimumUnits && configuration.getLimit() == pending.limit) {
                    return RateLimitDecision.quotaExhausted(storageKey, configuration.getRuleId(),
                            pending.result.getRetryAfterMillis());
                }
            } else if (owner) {
                // Joining callers consume from the shared lease without claiming another grant.
                grantedToCaller = pending.result.getGrantedUnits();
            }
            // A grant alone is not admission. Recheck expiry and the current shared balance,
            // since other callers may have consumed units before this caller acquired the lock.
        }
    }

    private void submit(KeyState state, PendingAcquisition pending, String storageKey, RateLimitConfiguration configuration) {
        try {
            storage.acquireLeaseAsync(storageKey, configuration, configuration.calculateRequestedUnits(pending.minimumUnits),
                    pending.minimumUnits, pending.nowMillis).whenComplete((result, failure) -> complete(state, pending, result, failure));
        } catch (Throwable failure) {
            complete(state, pending, null, failure);
        }
    }

    /**
     * Records an acquisition's outcome, publishes any usable grant once, and releases its waiters.
     * Called when the storage stage completes or when submission itself throws; completion can
     * run inline or on another thread, even after the initiating caller has stopped waiting.
     * <p>
     * The same per-key monitor used by admission protects publication and pending ownership.
     * Only the acquisition still registered in {@code state.pending} may update this state;
     * duplicate or stale callbacks cannot publish another copy or clear a newer acquisition.
     * <p>
     * A grant must cover the acquisition's minimum and remain unexpired before it becomes the
     * shared local lease. Its full balance and original expiry are retained. This method does
     * not consume any caller's cost: callers recheck and consume after waking. Expired grants
     * are not installed locally and their storage reservations are not refunded.
     * <p>
     * The completion signal finishes normally for both success and failure. Waiters inspect the
     * separately recorded outcome so backend exception identity is preserved. Domain failure
     * policy and each caller's final admission decision are handled outside this callback.
     *
     * @param state the local coordinator owning the acquisition and shared lease
     * @param pending the acquisition whose completion is being reported
     * @param result the storage grant or quota rejection; may be null on failure
     * @param failure the submission or asynchronous acquisition error, or null on normal completion
     */
    private void complete(KeyState state, PendingAcquisition pending, RateLimitLeaseResult result, Throwable failure) {
        synchronized (state) {
            // Match the acquisition object, not just the key: an old callback must not
            // overwrite a later grant or release another acquisition's ownership.
            if (state.pending != pending) {
                return;
            }
            // Record the outcome before signalling, retaining the reported failure unchanged.
            pending.failure = failure;
            pending.result = result;
            if (failure == null) {
                // Missing results and undersized grants violate the storage contract; neither
                // is a usable grant or a confirmed quota rejection.
                if (result == null) {
                    pending.failure = new DomibusRateLimitException("Storage completed without a lease result");
                } else if (result.isGranted()) {
                    if (result.getGrantedUnits() < pending.minimumUnits) {
                        pending.failure = new DomibusRateLimitException("Storage grant is smaller than the requested minimum");
                    } else if (result.getExpiresAtMillis() > clock.millis()) {
                        // Expiry is exclusive: now == expiresAtMillis is already too late.
                        // The deadline uses the original acquisition timestamp, so a delayed
                        // successful reply may already be expired and must not be installed.
                        // Install the full batch without extending its expiry; each caller
                        // checks expiry again before consuming its own units.
                        state.lease = new LocalRateLimitLease(result.getGrantedUnits(), result.getExpiresAtMillis());
                    }
                    // An already expired grant adds no local units. Its result remains recorded;
                    // callers will recheck the balance and may acquire again within their budget.
                }
            }
            // Actual completion releases ownership even when every original caller has left.
            // A new acquisition can be registered only after this monitor is released.
            state.pending = null;
            // Signal completion, not success: waiters read pending.failure/result after waking.
            // Exceptional completion here could make CompletableFuture.get unwrap a backend
            // CompletionException and incorrectly change which failures are bypassable.
            pending.completed.complete(null);
        }
    }

    /**
     * Waits for a shared acquisition's completion signal using this caller's remaining budget.
     * Must be called outside the per-key monitor so the completion handler can acquire that
     * monitor, publish the outcome and release waiting callers.
     * <p>
     * The supplied deadline is shared across rules and acquisition attempts; waiting here never
     * restarts it. An already completed signal can be observed even when no waiting time remains.
     * Timeout or interruption ends this caller's wait without cancelling the storage operation,
     * completing its signal, or clearing its pending ownership. Other callers and late completion
     * continue using the same tracked acquisition.
     * <p>
     * Normal return means that the outcome has been recorded. The caller must still inspect
     * {@code pending.failure} and {@code pending.result}, then recheck and consume valid local
     * units before admitting the request. Backend failures are recorded separately from this
     * normally completed signal to preserve their exception identity.
     *
     * @param pending the shared acquisition whose outcome the caller is waiting for
     * @param budget the evaluation's existing monotonic acquisition deadline
     * @param storageKey the complete limiter key included in timeout diagnostics
     * @throws DomibusRateLimitAcquisitionTimeoutException if the signal is unavailable when waiting times out
     * @throws DomibusRateLimitCancellationException if waiting is interrupted; the interrupt flag is restored
     * @throws DomibusRateLimitException if the completion signal unexpectedly completes exceptionally
     */
    private void await(PendingAcquisition pending, RateLimitAcquisitionBudget budget, String storageKey) {
        try {
            // Use only the time left across prior waits and rules. With zero nanoseconds,
            // get can still return immediately if the outcome has already been signalled.
            pending.completed.get(budget.remainingNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException failure) {
            // get clears the interrupt flag when it throws; preserve cancellation for callers.
            Thread.currentThread().interrupt();
            throw new DomibusRateLimitCancellationException("Rate limiter acquisition was interrupted", failure);
        } catch (TimeoutException failure) {
            // Report this caller's timeout while leaving the shared acquisition tracked.
            // The configured service applies the rule's failure policy to this exception.
            throw new DomibusRateLimitAcquisitionTimeoutException(storageKey);
        } catch (ExecutionException failure) {
            // complete stores backend errors in pending.failure and signals normally, so
            // an exceptional signal indicates an internal completion-contract violation.
            throw new DomibusRateLimitException("Invalid acquisition completion signal", failure);
        }
    }

    /** Stops rule evaluation or acquisition when the caller is interrupted, preserving its interrupt flag. */
    static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new DomibusRateLimitCancellationException("Rate limiter evaluation was interrupted",
                    new InterruptedException("Caller interrupted"));
        }
    }

    private static void throwFailure(Throwable failure) {
        if (failure instanceof CancellationException) {
            throw new DomibusRateLimitCancellationException("Rate limiter acquisition was cancelled", failure);
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        throw new DomibusRateLimitException("Rate limiter acquisition failed", failure);
    }

    private static class KeyState {
        private LocalRateLimitLease lease;
        private PendingAcquisition pending;
    }

    private static class PendingAcquisition {
        private final long minimumUnits;
        private final long nowMillis;
        private final long limit;
        private final CompletableFuture<Void> completed = new CompletableFuture<>();
        private RateLimitLeaseResult result;
        private Throwable failure;

        private PendingAcquisition(long minimumUnits, long nowMillis, long limit) {
            this.minimumUnits = minimumUnits;
            this.nowMillis = nowMillis;
            this.limit = limit;
        }
    }
}
