package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimiterService;

/**
 * Selects the low-level rate limiter service that keeps a domain's quota in the storage its configuration selects.
 */
@FunctionalInterface
public interface RateLimiterServiceProvider {

    /**
     * @param domain the domain whose rules are evaluated
     * @param configuration the domain's current rate limiter configuration, which selects the storage
     * @return the service holding the domain's quota in the selected storage
     * @throws DomibusRateLimitException if the selected storage can't be used; this is a configuration error,
     *         not a storage-availability failure, so the domain's storage failure action doesn't apply
     */
    RateLimiterService getRateLimiterService(Domain domain, DomainRateLimiterConfiguration configuration);
}
