package eu.domibus.api.ratelimit;

/**
 * Core rate limiter service. Specific Domibus flows provide the key and configuration.
 */
public interface RateLimiterService {

    /**
     * Attempts to consume one unit for a resolved rule.
     *
     * @see #tryConsume(RateLimitKey, RateLimitConfiguration, long)
     */
    RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration);

    /**
     * Attempts to consume the full cost, using valid local units before acquiring another lease.
     * Earlier grants remain usable through their original expiry after a numeric limit reduction.
     * If local units cannot cover a cost greater than the allowance, the attempt is rejected
     * without acquiring more units and without a retry estimate.
     *
     * @param key resolved domain, direction and matching values
     * @param configuration the rule's current algorithm settings
     * @param requestCost positive cost in the rule's units
     * @return acceptance, temporary quota exhaustion with a retry estimate, or an oversized-cost rejection
     * @throws DomibusRateLimitException if required arguments are missing or the cost is not positive
     * @throws DomibusRateLimitStorageException if a recognized storage-availability failure prevents acquisition;
     *         the core does not apply the configured per-rule failure policy
     */
    RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost);

    /**
     * Evaluates a rule using the deadline shared by its enclosing evaluation.
     * Timeout or cancellation ends this caller's wait without cancelling the pending refill.
     */
    RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost,
                                 RateLimitAcquisitionBudget budget);
}
