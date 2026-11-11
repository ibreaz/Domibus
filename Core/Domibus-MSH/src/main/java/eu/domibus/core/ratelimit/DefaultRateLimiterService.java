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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.api.ratelimit.RateLimitValidation.requirePositive;

/** Synchronous admission with one tracked asynchronous refill per local key. */
public class DefaultRateLimiterService implements RateLimiterService {
    protected final RateLimiterStorage storage;

    protected final Clock clock;

    protected final long acquireTimeoutMillis;

    private final ConcurrentMap<String, LeaseCoordinator> coordinators = new ConcurrentHashMap<>();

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
        final LeaseCoordinator coordinator = coordinators.computeIfAbsent(storageKey,
                keyForCoordinator -> new LeaseCoordinator(keyForCoordinator, storage, clock));
        return coordinator.tryConsume(configuration, requestCost, budget);
    }

    /** Stops rule evaluation or acquisition when the caller is interrupted, preserving its interrupt flag. */
    static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new DomibusRateLimitCancellationException("Rate limiter evaluation was interrupted",
                    new InterruptedException("Caller interrupted"));
        }
    }
}
