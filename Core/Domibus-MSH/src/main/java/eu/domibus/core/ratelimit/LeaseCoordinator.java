package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitAcquisitionTimeoutException;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitAcquisitionBudget;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;

import java.time.Clock;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static eu.domibus.core.ratelimit.DefaultRateLimiterService.checkInterrupted;

/**
 * Owns the local leases and the single pending storage refill for one key. Its monitor protects
 * all transfers between the shared pool and a caller's hold. Only a caller can spend its quota.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
final class LeaseCoordinator {

    /** Identifies this quota in local decisions and storage requests. */
    private final String storageKey;

    private final RateLimiterStorage rateLimiterStorage;

    private final Clock clock;

    /** Unspent units available to any caller for this key, grouped by expiry. */
    private final LocalRateLimitLeasePool availableLeases = new LocalRateLimitLeasePool();

    /** Refill shared by callers for this key until storage reports its outcome. */
    private PendingAcquisition pendingRefill;

    /** Binds the pool and its storage refills to the same quota key. */
    LeaseCoordinator(String storageKey, RateLimiterStorage rateLimiterStorage, Clock clock) {
        this.storageKey = storageKey;
        this.rateLimiterStorage = rateLimiterStorage;
        this.clock = clock;
    }

    /** Rechecks the caller's full cost after each shared refill, within the original deadline. */
    RateLimitDecision tryConsume(RateLimitConfiguration configuration, long requestCost,
                                 RateLimitAcquisitionBudget budget) {
        final ConsumptionAttempt attempt = new ConsumptionAttempt(requestCost);
        try {
            while (true) {
                final RateLimitDecision decision = consumeOrPrepareRefill(attempt, configuration, budget);
                if (decision != null) {
                    return decision;
                }
                // Wait outside the monitor so other callers can join and the callback can publish the grant.
                submitIfOwnerAndAwaitRefill(attempt, configuration, budget);
            }
        } finally {
            if (attempt.heldUnits != null) {
                releaseHold(attempt);
            }
        }
    }

    /**
     * Under the key's lock, returns a final decision or null after selecting a refill to await.
     * Uses one timestamp for expiry, the shortfall and the caller's local contribution.
     */
    private synchronized RateLimitDecision consumeOrPrepareRefill(ConsumptionAttempt attempt,
                                                                   RateLimitConfiguration configuration,
                                                                   RateLimitAcquisitionBudget budget) {
        // An interrupt can arrive while acquiring the lock. Check before spending quota or starting a refill.
        checkInterrupted();
        final long nowMillis = clock.millis();
        final long requestCost = attempt.requestCost;
        if (attempt.heldUnits != null) {
            // Recombine only this caller's live units before spending in earliest-expiry order.
            attempt.heldUnits.transferAllTo(availableLeases, nowMillis);
        }
        if (availableLeases.tryConsume(requestCost, nowMillis)) {
            final long remaining = availableLeases.availableUnits(nowMillis);
            return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), attempt.grantedToCaller, remaining);
        }
        // A grant made before a limit reduction can still cover the full request locally.
        if (requestCost > configuration.getLimit()) {
            return RateLimitDecision.costExceedsLimit(storageKey, configuration.getRuleId(), requestCost,
                    configuration.getLimit());
        }

        // The shortfall is the minimum storage grant needed while the local contribution remains valid.
        // For example, a 6-byte payload with 4 bytes of quota left locally needs only 2 more.
        // With a 5-byte refill batch, the node asks for 5 bytes and can accept a grant as small as 2.
        final long available = availableLeases.availableUnits(nowMillis);
        final long shortfall = requestCost - available;
        // Reuse a shared refill's retry delay only if storage denied this exact shortfall under the same limit.
        // For example, if storage denied a caller that needed 6 bytes, a waiter needing only 2 can try again.
        if (attempt.refill != null && attempt.refill.denied(shortfall, configuration.getLimit())) {
            return RateLimitDecision.quotaExhausted(storageKey, configuration.getRuleId(),
                    attempt.refill.result.getRetryAfterMillis());
        }
        if (pendingRefill == null && budget.remainingNanos() == 0) {
            throw new DomibusRateLimitAcquisitionTimeoutException(storageKey);
        }
        attempt.heldUnits = holdContribution(available, attempt.heldUnits, nowMillis);
        if (pendingRefill == null) {
            pendingRefill = new PendingAcquisition(attempt, shortfall, nowMillis, configuration.getLimit());
        }
        attempt.refill = pendingRefill;
        return null;
    }

    /**
     * Sets aside the caller's contribution under the key's lock. A caller contributing zero
     * units can use the shared refill but has no prior claim on its grant.
     */
    private LocalRateLimitLeasePool holdContribution(long available, LocalRateLimitLeasePool previousHold, long nowMillis) {
        if (available == 0) {
            return null;
        }
        final LocalRateLimitLeasePool hold = previousHold == null ? new LocalRateLimitLeasePool() : previousHold;
        availableLeases.transferAllTo(hold, nowMillis);
        return hold;
    }

    /** Outside the monitor, only the owner submits the refill. Each caller waits using its own budget. */
    private void submitIfOwnerAndAwaitRefill(ConsumptionAttempt attempt, RateLimitConfiguration configuration,
                                             RateLimitAcquisitionBudget budget) {
        final PendingAcquisition refill = attempt.refill;
        if (refill.owner == attempt) {
            submit(refill, configuration);
        }
        final RateLimitLeaseResult result = await(refill, budget);
        if (refill.owner == attempt && result.isGranted()) {
            attempt.grantedToCaller = result.getGrantedUnits();
        }
    }

    /** Submits one storage reservation with the owner's shortfall as its minimum acceptable grant. */
    private void submit(PendingAcquisition refill, RateLimitConfiguration configuration) {
        try {
            final long requestedUnits = configuration.calculateRequestedUnits(refill.minimumUnits);
            rateLimiterStorage.acquireLeaseAsync(storageKey, configuration, requestedUnits, refill.minimumUnits, refill.nowMillis)
                    .whenComplete((result, failure) -> complete(refill, result, failure));
        } catch (Throwable failure) {
            complete(refill, null, failure);
        }
    }

    /**
     * Publishes the registered refill once and wakes its waiters, even if the owner has timed
     * out. The storage call can complete inline, asynchronously, or by throwing at submission.
     */
    private synchronized void complete(PendingAcquisition refill, RateLimitLeaseResult result, Throwable failure) {
        // A duplicate callback must never clear a newer refill or publish another copy of a grant.
        if (pendingRefill != refill) {
            return;
        }
        refill.failure = failure;
        refill.result = result;
        if (failure == null) {
            if (result == null) {
                refill.failure = new DomibusRateLimitException("Storage completed without a lease result");
            } else if (result.isGranted()) {
                if (result.getGrantedUnits() < refill.minimumUnits) {
                    refill.failure = new DomibusRateLimitException("Storage grant is smaller than the requested minimum");
                } else {
                    publishGrant(refill.owner, result);
                }
            }
        }
        pendingRefill = null;
        // Signal normally so CompletableFuture.get does not unwrap a backend CompletionException.
        // Waiters read the original failure when applying the rule's storage failure policy.
        refill.completed.complete(null);
    }

    /** Under the lock, reserves the waiting owner's share of a valid grant and makes the excess available. */
    private void publishGrant(ConsumptionAttempt owner, RateLimitLeaseResult result) {
        final long nowMillis = clock.millis();
        availableLeases.addGrant(result.getGrantedUnits(), result.getExpiresAtMillis(), nowMillis);
        if (owner.heldUnits != null) {
            // If the 6-byte caller still holds 4 valid bytes and storage grants 5, keep 6 for
            // that caller and leave the other 3 available to waiters.
            owner.heldUnits.transferAllTo(availableLeases, nowMillis);
            availableLeases.transferUpTo(owner.requestCost, owner.heldUnits, nowMillis);
        }
    }

    /** Returns the caller's live units when it exits. Any later grant sees that the hold has gone. */
    private synchronized void releaseHold(ConsumptionAttempt attempt) {
        // If the owner times out holding 4 valid bytes, others can spend those 4 before the refill arrives.
        attempt.heldUnits.transferAllTo(availableLeases, clock.millis());
        attempt.heldUnits = null;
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
     * @return the shared storage outcome for this refill
     * @throws DomibusRateLimitAcquisitionTimeoutException if the signal is unavailable when waiting times out
     * @throws DomibusRateLimitCancellationException if waiting is interrupted; the interrupt flag is restored
     * @throws DomibusRateLimitException if the completion signal unexpectedly completes exceptionally
     */
    private RateLimitLeaseResult await(PendingAcquisition pending, RateLimitAcquisitionBudget budget) {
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
            // The coordinator stores backend errors in pending.failure and signals normally, so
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

    /** Propagates the original storage failure to every waiter and maps cancellation to a Domibus exception. */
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

    /** One caller's progress across refills. The coordinator protects its held units under the key's lock. */
    private static final class ConsumptionAttempt {
        /** Full charge for this rule, measured in requests or payload bytes. */
        private final long requestCost;

        /** Units held for this caller at their original expiries. Only the caller assigns the pool. */
        private LocalRateLimitLeasePool heldUnits;

        /** Most recent refill this caller started or joined. Its outcome is checked when the caller wakes. */
        private PendingAcquisition refill;

        /** Size of the last grant from a refill this caller started, or zero if it received none. */
        private long grantedToCaller;

        /** Keeps the original full cost through every balance recheck. */
        private ConsumptionAttempt(long requestCost) {
            this.requestCost = requestCost;
        }
    }

    /** One shared storage operation. Its owner may finish waiting before the operation completes. */
    private static final class PendingAcquisition {
        private final ConsumptionAttempt owner;

        private final long minimumUnits;

        private final long nowMillis;

        private final long limit;

        private final CompletableFuture<Void> completed = new CompletableFuture<>();

        private RateLimitLeaseResult result;

        private Throwable failure;

        /** Captures the owner's shortfall and numeric allowance so waiters can assess a shared denial. */
        private PendingAcquisition(ConsumptionAttempt owner, long minimumUnits, long nowMillis, long limit) {
            this.owner = owner;
            this.minimumUnits = minimumUnits;
            this.nowMillis = nowMillis;
            this.limit = limit;
        }

        /** Checks whether storage denied the minimum and allowance required by this caller now. */
        private boolean denied(long shortfall, long currentLimit) {
            return !result.isGranted() && minimumUnits == shortfall && limit == currentLimit;
        }
    }
}
