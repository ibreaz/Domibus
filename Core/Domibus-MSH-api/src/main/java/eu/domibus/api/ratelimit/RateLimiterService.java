package eu.domibus.api.ratelimit;

/**
 * Core rate limiter service. Specific Domibus flows provide the key and configuration.
 * */
public interface RateLimiterService {

    RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration);

    RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost);
}
