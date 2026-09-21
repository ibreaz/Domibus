package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimiterService;

import java.util.EnumMap;
import java.util.Map;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Selects the low-level rate limiter service for the configured storage strategy.
 */
public class RateLimiterServiceProvider {

    protected final EnumMap<RateLimiterStorageType, RateLimiterService> services;

    public RateLimiterServiceProvider(Map<RateLimiterStorageType, RateLimiterService> services) {
        requireNotNull(services, "services");
        this.services = new EnumMap<>(RateLimiterStorageType.class);
        this.services.putAll(services);
    }

    public RateLimiterService getRateLimiterService(RateLimiterStorageType storageType) {
        requireNotNull(storageType, "storageType");
        final RateLimiterService rateLimiterService = services.get(storageType);
        if (rateLimiterService == null) {
            throw new DomibusRateLimitException("No rate limiter service configured for storage type [" + storageType.getKey() + "]");
        }
        return rateLimiterService;
    }
}
