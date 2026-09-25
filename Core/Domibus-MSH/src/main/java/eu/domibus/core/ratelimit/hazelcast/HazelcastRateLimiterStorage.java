package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.core.HazelcastInstance;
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
    protected final RateLimiterHazelcastMapConfiguration mapConfiguration;

    /**
     * Opens storage only after the production factory has verified its map policy.
     * Retention is also checked for each acquisition, including rules supplied directly through
     * RateLimiterService or changed after this storage instance was created.
     */
    public HazelcastRateLimiterStorage(HazelcastInstance hazelcastInstance,
                                      RateLimiterHazelcastMapConfiguration mapConfiguration) {
        this.mapConfiguration = requireNotNull(mapConfiguration, "mapConfiguration");
        this.map = new RateLimiterHazelcastMapFactory(hazelcastInstance).createRateLimiterMap(mapConfiguration);
    }

    @Override
    public RateLimitLeaseResult acquireLease(String storageKey,
                                             RateLimitConfiguration configuration,
                                             long requestedUnits,
                                             long minimumUnits,
                                             long nowMillis) {
        // Local arithmetic only; no extra distributed lookup or write is needed for this validation.
        mapConfiguration.validateRetention(configuration);
        return map.executeOnKey(storageKey, new AcquireRateLimitLeaseEntryProcessor(configuration, requestedUnits, minimumUnits, nowMillis));
    }
}
