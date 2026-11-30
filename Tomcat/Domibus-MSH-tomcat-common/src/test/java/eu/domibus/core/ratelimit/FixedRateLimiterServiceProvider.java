package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimiterService;

import java.util.Map;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Serves the limiter a test registered for each storage type, whatever the domain, so the test controls the clock
 * and the storage of the limiter it checks. A storage type without a limiter is a configuration error.
 *
 * @author Ionut Breaz
 */
class FixedRateLimiterServiceProvider implements RateLimiterServiceProvider {

    private final Map<RateLimiterStorageType, RateLimiterService> services;

    FixedRateLimiterServiceProvider(Map<RateLimiterStorageType, RateLimiterService> services) {
        this.services = Map.copyOf(requireNotNull(services, "services"));
    }

    @Override
    public RateLimiterService getRateLimiterService(Domain domain, DomainRateLimiterConfiguration configuration) {
        final RateLimiterStorageType storageType = configuration.getStorageType();
        final RateLimiterService rateLimiterService = services.get(storageType);
        if (rateLimiterService == null) {
            throw new DomibusRateLimitException("No rate limiter service configured for storage type [" + storageType.getKey() + "]");
        }
        return rateLimiterService;
    }
}
