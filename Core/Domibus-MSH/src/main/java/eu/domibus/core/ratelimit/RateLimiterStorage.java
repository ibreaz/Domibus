package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;

/**
 * Storage abstraction used by the core rate limiter.
 * */
public interface RateLimiterStorage {

    RateLimitLeaseResult acquireLease(String storageKey,
                                      RateLimitConfiguration configuration,
                                      long requestedUnits,
                                      long minimumUnits,
                                      long nowMillis);
}
