package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;

/**
 * Storage abstraction used by the core rate limiter.
 * */
public interface RateLimiterStorage {

    /**
     * Attempts an atomic reservation, without applying a domain's storage-failure action.
     * A backend failure does not provide a lease or establish quota exhaustion. Its reservation
     * may still have been recorded remotely and must not be refunded or retried here.
     *
     * @throws DomibusRateLimitStorageException only for a recognized storage-availability failure,
     *         preserving its cause; validation, configuration, execution, cancellation and
     *         interruption errors must remain outside this boundary
     */
    RateLimitLeaseResult acquireLease(String storageKey,
                                      RateLimitConfiguration configuration,
                                      long requestedUnits,
                                      long minimumUnits,
                                      long nowMillis);
}
