package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimiterService;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Core token-leasing rate limiter.
 * */
public class DefaultRateLimiterService implements RateLimiterService {

    protected final RateLimiterStorage storage;
    protected final Clock clock;
    protected final ConcurrentMap<String, LocalRateLimitLease> localLeases = new ConcurrentHashMap<>();

    public DefaultRateLimiterService(RateLimiterStorage storage, Clock clock) {
        this.storage = requireNotNull(storage, "storage");
        this.clock = requireNotNull(clock, "clock");
    }

    @Override
    public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration) {
        return tryConsume(key, configuration, 1L);
    }

    @Override
    public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost) {
        requireNotNull(key, "key");
        requireNotNull(configuration, "configuration");
        if (requestCost <= 0) {
            throw new DomibusRateLimitException("requestCost must be greater than zero");
        }

        final long nowMillis = clock.millis();
        final String storageKey = key.toStorageKey();
        final String localLeaseKey = createLocalLeaseKey(storageKey, configuration);
        final LocalRateLimitLease localLease = localLeases.get(localLeaseKey);

        if (localLease != null && localLease.tryConsume(requestCost, nowMillis)) {
            return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), 0L, localLease.getRemainingUnits());
        }

        localLeases.remove(localLeaseKey, localLease);
        final long requestedUnits = configuration.calculateRequestedUnits(requestCost);
        final RateLimitLeaseResult lease = storage.acquireLease(storageKey, configuration, requestedUnits, requestCost, nowMillis);
        if (!lease.isGranted() || lease.getGrantedUnits() < requestCost) {
            return RateLimitDecision.rejected(storageKey, configuration.getRuleId(), lease.getRetryAfterMillis());
        }

        final long remainingLocalUnits = lease.getGrantedUnits() - requestCost;
        if (remainingLocalUnits > 0) {
            localLeases.put(localLeaseKey, new LocalRateLimitLease(remainingLocalUnits, lease.getExpiresAtMillis()));
        }

        return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), lease.getGrantedUnits(), remainingLocalUnits);
    }

    protected String createLocalLeaseKey(String storageKey, RateLimitConfiguration configuration) {
        return storageKey
                + ";rule=" + configuration.getRuleId()
                + ";limit=" + configuration.getLimit()
                + ";windowMillis=" + configuration.getWindowMillis()
                + ";bucketMillis=" + configuration.getBucketMillis()
                + ";costType=" + configuration.getCostType();
    }
}
