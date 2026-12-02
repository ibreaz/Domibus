package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimiterService;

/**
 * Selects the low-level rate limiter service that keeps a domain's quota in the storage its configuration selects.
 */
public interface RateLimiterServiceProvider {

    /**
     * @param domain the domain whose rules are evaluated
     * @param configuration the domain's current rate limiter configuration, which selects the storage
     * @return the service holding the domain's quota in the selected storage
     * @throws DomibusRateLimitStorageException if the selected storage is unavailable while it is opened; the
     *         domain's storage failure action applies, as to an unavailable storage during an acquisition
     * @throws DomibusRateLimitException if the selected storage can't be used; this is a configuration error,
     *         not a storage-availability failure, so the domain's storage failure action doesn't apply
     */
    RateLimiterService getRateLimiterService(Domain domain, DomainRateLimiterConfiguration configuration);
}
