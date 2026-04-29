package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import eu.domibus.core.ratelimit.RateLimiterClusterState;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Creates the dedicated Hazelcast map used by the rate limiter.
 * */
public class RateLimiterHazelcastMapFactory {

    protected final HazelcastInstance hazelcastInstance;

    public RateLimiterHazelcastMapFactory(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = requireNotNull(hazelcastInstance, "hazelcastInstance");
    }

    public IMap<String, RateLimiterClusterState> createRateLimiterMap(RateLimiterHazelcastMapConfiguration configuration) {
        if (hazelcastInstance.getConfig().getMapConfigOrNull(configuration.getMapName()) == null) {
            hazelcastInstance.getConfig().addMapConfig(createMapConfig(configuration));
        }
        return hazelcastInstance.getMap(configuration.getMapName());
    }

    protected MapConfig createMapConfig(RateLimiterHazelcastMapConfiguration configuration) {
        MapConfig mapConfig = new MapConfig(configuration.getMapName());
        mapConfig.setBackupCount(configuration.getBackupCount());
        mapConfig.setTimeToLiveSeconds(configuration.getTimeToLiveSeconds());
        mapConfig.setMaxIdleSeconds(configuration.getMaxIdleSeconds());
        mapConfig.setNearCacheConfig(null);

        EvictionConfig evictionConfig = new EvictionConfig()
                .setEvictionPolicy(EvictionPolicy.LRU)
                .setMaxSizePolicy(MaxSizePolicy.ENTRY_COUNT)
                .setSize(configuration.getMaxEntries());
        mapConfig.setEvictionConfig(evictionConfig);
        return mapConfig;
    }
}
