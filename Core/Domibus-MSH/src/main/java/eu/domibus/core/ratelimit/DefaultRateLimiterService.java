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
     * Callers for a complete storage key share valid local leases and at most one pending acquisition.
     * Under the key's monitor, a request either spends its full cost or holds its valid contribution
     * while waiting for the missing units. Storage submission and waiting happen outside the monitor.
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
        // Let an already-interrupted caller exit before it waits for the key's lock.
        checkInterrupted();
        final String storageKey = key.toStorageKey(configuration);
        // Callers for the same key share a lock so they cannot spend the same units twice.
        final KeyState state = keys.computeIfAbsent(storageKey, ignored -> new KeyState());
        final ConsumptionAttempt attempt = new ConsumptionAttempt(storageKey, configuration, requestCost, budget);
        try {
            while (true) {
                synchronized (state) {
                    final RateLimitDecision decision = attempt.consumeOrPrepareRefill(state);
                    if (decision != null) {
                        return decision;
                    }
                }
                // The completion callback needs the same lock to publish the grant and wake its waiters.
                attempt.submitIfOwnerAndAwaitRefill(state);
                // Recheck under the lock because leases can expire or other callers can spend shared units.
            }
        } finally {
            attempt.releaseHold(state);
        }
    }

    /**
     * One caller's progress across refills. Only the calling thread updates these fields.
     * The key's monitor protects the lease pools shared with the completion callback.
     */
    private final class ConsumptionAttempt {
        /** Identifies the quota this caller shares with other callers, both locally and in storage. */
        private final String storageKey;

        /** Rule settings used to check the limit and size each refill during this attempt. */
        private final RateLimitConfiguration configuration;

        /** Full charge for this rule, measured in requests or payload bytes. */
        private final long requestCost;

        /** One deadline shared across matching rules and all refill waits for this request. */
        private final RateLimitAcquisitionBudget budget;

        /** Local units set aside for this caller while it waits. Each keeps its original expiry. */
        private LocalRateLimitLeasePool heldUnits;

        /** Most recent refill this caller started or joined. Its outcome is checked when the caller wakes. */
        private PendingAcquisition refill;

        /** True when this caller is responsible for submitting the current refill to storage. */
        private boolean refillOwner;

        /** Size of the last grant from a refill this caller started, or zero if it received none. */
        private long grantedToCaller;

        /** Keeps the original request cost and acquisition deadline through every balance recheck. */
        private ConsumptionAttempt(String storageKey, RateLimitConfiguration configuration, long requestCost,
                                   RateLimitAcquisitionBudget budget) {
            this.storageKey = storageKey;
            this.configuration = configuration;
            this.requestCost = requestCost;
            this.budget = budget;
        }

        /**
         * Called under the key's lock. Returns a final decision or null after registering or joining
         * a refill. Uses the same timestamp to check expiry, calculate the shortfall and hold local units.
         */
        private RateLimitDecision consumeOrPrepareRefill(KeyState state) {
            // An interrupt can arrive while acquiring the lock. Check before spending quota or starting a refill.
            checkInterrupted();
            final long nowMillis = clock.millis();
            if (heldUnits != null) {
                // Recombine only this caller's live units before spending in earliest-expiry order.
                heldUnits.transferAllTo(state.availableLeases, nowMillis);
            }
            if (state.availableLeases.tryConsume(requestCost, nowMillis)) {
                final long remaining = state.availableLeases.availableUnits(nowMillis);
                return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), grantedToCaller, remaining);
            }
            // A grant made before a limit reduction can still cover the full request locally.
            if (requestCost > configuration.getLimit()) {
                return RateLimitDecision.costExceedsLimit(storageKey, configuration.getRuleId(), requestCost,
                        configuration.getLimit());
            }

            // The shortfall is the minimum storage must grant for this request, even if the normal batch is larger.
            // For example, a 6-byte payload with 4 bytes of quota left locally needs only 2 more.
            // With a 5-byte refill batch, the node asks for 5 bytes and can accept a grant as small as 2.
            final long available = state.availableLeases.availableUnits(nowMillis);
            final long shortfall = requestCost - available;
            // Reuse a shared refill's retry delay only if storage denied this exact shortfall under the same limit.
            // For example, if storage denied a caller that needed 6 bytes, a waiter needing only 2 can try again.
            if (refill != null && refill.denied(shortfall, configuration.getLimit())) {
                return RateLimitDecision.quotaExhausted(storageKey, configuration.getRuleId(),
                        refill.result.getRetryAfterMillis());
            }
            prepareRefill(state, available, shortfall, nowMillis);
            return null;
        }

        /** Holds this caller's contribution and selects one shared acquisition before releasing the lock. */
        private void prepareRefill(KeyState state, long available, long shortfall, long nowMillis) {
            refillOwner = state.pending == null;
            if (refillOwner && budget.remainingNanos() == 0) {
                throw new DomibusRateLimitAcquisitionTimeoutException(storageKey);
            }
            // Other callers cannot spend these units while this caller waits for the shortfall.
            heldUnits = state.holdContribution(available, heldUnits, nowMillis);
            if (refillOwner) {
                state.pending = new PendingAcquisition(shortfall, nowMillis, configuration.getLimit(), requestCost, heldUnits);
            }
            refill = state.pending;
        }

        /**
         * Runs outside the key's lock. Only the owner submits and reports the grant. All callers
         * wait on the selected acquisition, then recheck their live units before admission.
         */
        private void submitIfOwnerAndAwaitRefill(KeyState state) {
            if (refillOwner) {
                submit(state, refill, storageKey, configuration);
            }
            final RateLimitLeaseResult result = await(refill, budget, storageKey);
            if (refillOwner && result.isGranted()) {
                grantedToCaller = result.getGrantedUnits();
            }
        }

        /**
         * Returns this caller's still-valid units under the lock. If a timeout or interruption
         * ends the wait first, detach the hold so a late grant is available to other callers.
         */
        private void releaseHold(KeyState state) {
            if (heldUnits == null) {
                return;
            }
            synchronized (state) {
                if (state.pending != null && state.pending.ownerHold == heldUnits) {
                    // If the owner times out holding 4 valid bytes, those become available as soon as we unlock.
                    // A refill that arrives later can then serve other callers too.
                    state.pending.ownerHold = null;
                }
                heldUnits.transferAllTo(state.availableLeases, clock.millis());
            }
        }
    }

    /** Submits one atomic reservation with the owner's shortfall as its minimum acceptable grant. */
    private void submit(KeyState state, PendingAcquisition pending, String storageKey, RateLimitConfiguration configuration) {
        try {
            final long requestedUnits = configuration.calculateRequestedUnits(pending.minimumUnits);
            storage.acquireLeaseAsync(storageKey, configuration, requestedUnits, pending.minimumUnits, pending.nowMillis)
                    .whenComplete((result, failure) -> complete(state, pending, result, failure));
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
     * A grant must cover the acquisition's minimum. Valid grant units keep their original expiry.
     * A waiting partial owner has first claim on the units needed to complete its hold. Other callers
     * can use any excess immediately. Only the request thread can commit a debit after waking.
     * <p>
     * The completion signal finishes normally for both success and failure. Waiters inspect the
     * separately recorded outcome so backend exception identity is preserved. Domain failure
     * policy and each caller's final admission decision are handled outside this callback.
     *
     * @param state the local coordinator owning the acquisition and shared leases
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
                    } else {
                        publishGrant(state, pending, result);
                    }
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
     * Publishes a grant once under the key's monitor. An active partial owner can combine the grant
     * with its own still-valid units before a waiter takes them. A timed-out owner has released its
     * hold, so the full valid grant enters the shared balance. Publication never spends the hold.
     */
    private void publishGrant(KeyState state, PendingAcquisition pending, RateLimitLeaseResult result) {
        final long nowMillis = clock.millis();
        state.availableLeases.addGrant(result.getGrantedUnits(), result.getExpiresAtMillis(), nowMillis);
        if (pending.ownerHold != null) {
            // For example, if the 6-byte caller still holds 4 valid bytes and storage grants 5,
            // set aside 6 for that caller and leave the other 3 available to waiters.
            pending.ownerHold.transferAllTo(state.availableLeases, nowMillis);
            state.availableLeases.transferUpTo(pending.requestCost, pending.ownerHold, nowMillis);
            pending.ownerHold = null;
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
     * After the completion signal, propagates a recorded backend failure to each waiter. A caller
     * receiving a grant still needs to recheck and consume its full cost under the key's monitor.
     *
     * @param pending the shared acquisition whose outcome the caller is waiting for
     * @param budget the evaluation's existing monotonic acquisition deadline
     * @param storageKey the complete limiter key included in timeout diagnostics
     * @return the shared storage outcome for this refill
     * @throws DomibusRateLimitAcquisitionTimeoutException if the signal is unavailable when waiting times out
     * @throws DomibusRateLimitCancellationException if waiting is interrupted; the interrupt flag is restored
     * @throws DomibusRateLimitException if the completion signal unexpectedly completes exceptionally
     */
    private RateLimitLeaseResult await(PendingAcquisition pending, RateLimitAcquisitionBudget budget, String storageKey) {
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
        // A completed future can return with the interrupt flag set. Honour cancellation before handling a storage failure.
        checkInterrupted();
        if (pending.failure != null) {
            throwFailure(pending.failure);
        }
        return pending.result;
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

    /** All access to shared leases, pending ownership and request holds is under this key's monitor. */
    private static class KeyState {
        private final LocalRateLimitLeasePool availableLeases = new LocalRateLimitLeasePool();

        private PendingAcquisition pending;

        /**
         * After a full debit has failed, sets aside the available units at the same timestamp under
         * this key's monitor. Reuses the caller's emptied hold when possible. A caller contributing
         * zero units joins or starts the refill without claiming any part of the grant in advance.
         */
        private LocalRateLimitLeasePool holdContribution(long available, LocalRateLimitLeasePool previousHold, long nowMillis) {
            if (available == 0) {
                return null;
            }
            final LocalRateLimitLeasePool hold = previousHold == null ? new LocalRateLimitLeasePool() : previousHold;
            availableLeases.transferAllTo(hold, nowMillis);
            return hold;
        }
    }

    /** One shared storage operation, with the owner's protected contribution while it is waiting. */
    private static class PendingAcquisition {
        private final long minimumUnits;

        private final long nowMillis;

        private final long limit;

        private final long requestCost;

        private final CompletableFuture<Void> completed = new CompletableFuture<>();

        private LocalRateLimitLeasePool ownerHold;

        private RateLimitLeaseResult result;

        private Throwable failure;

        /** Records the requested minimum separately from the owner's full cost and optional hold. */
        private PendingAcquisition(long minimumUnits, long nowMillis, long limit, long requestCost,
                                   LocalRateLimitLeasePool ownerHold) {
            this.minimumUnits = minimumUnits;
            this.nowMillis = nowMillis;
            this.limit = limit;
            this.requestCost = requestCost;
            this.ownerHold = ownerHold;
        }

        /** Checks whether storage denied the minimum and allowance required by this caller now. */
        private boolean denied(long shortfall, long currentLimit) {
            return !result.isGranted() && minimumUnits == shortfall && limit == currentLimit;
        }
    }
}
