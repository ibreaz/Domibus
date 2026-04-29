package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.map.IMap;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.core.ratelimit.RateLimitLeaseResult;
import eu.domibus.core.ratelimit.RateLimiterClusterState;
import eu.domibus.core.ratelimit.RateLimiterStorage;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Hazelcast-backed storage using token leasing.
 * */
public class HazelcastRateLimiterStorage implements RateLimiterStorage {

    protected final IMap<String, RateLimiterClusterState> map;

    public HazelcastRateLimiterStorage(IMap<String, RateLimiterClusterState> map) {
        this.map = requireNotNull(map, "map");
    }

    @Override
    public RateLimitLeaseResult acquireLease(String storageKey,
                                             RateLimitConfiguration configuration,
                                             long requestedUnits,
                                             long minimumUnits,
                                             long nowMillis) {
        return map.executeOnKey(storageKey, new AcquireRateLimitLeaseEntryProcessor(configuration, requestedUnits, minimumUnits, nowMillis));
    }
}
