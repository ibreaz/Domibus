package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.InvalidConfigurationException;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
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

    /**
     * Registers the dedicated configuration before opening the map, or validates an existing one.
     * All domains sharing a map must agree on its expiration settings. Never change a live map's
     * settings: its entries may still contain history from earlier rule configurations.
     */
    public IMap<String, RateLimiterClusterState> createRateLimiterMap(RateLimiterHazelcastMapConfiguration configuration) {
        requireNotNull(configuration, "configuration");
        final String mapName = configuration.getMapName();
        try {
            if (hazelcastInstance.getConfig().getMapConfigOrNull(mapName) == null) {
                // A map opened with fallback settings cannot be reconfigured by registering its name later.
                if (hazelcastInstance.getDistributedObjects().stream()
                        .anyMatch(object -> object instanceof IMap && mapName.equals(object.getName()))) {
                    throw new DomibusRateLimitException("Rate limiter map [" + mapName
                            + "] was opened before its dedicated configuration was registered");
                }
                hazelcastInstance.getConfig().addMapConfig(createMapConfig(configuration));
            }
            validateExistingMap(hazelcastInstance.getConfig().findMapConfig(mapName), configuration);
            return hazelcastInstance.getMap(mapName);
        } catch (InvalidConfigurationException e) {
            throw new DomibusRateLimitException("Invalid Hazelcast configuration for rate limiter map [" + mapName + "]", e);
        }
    }

    protected void validateExistingMap(MapConfig actual, RateLimiterHazelcastMapConfiguration expected) {
        final EvictionConfig eviction = actual.getEvictionConfig();
        if (actual.getBackupCount() != 1 || actual.getAsyncBackupCount() != 0
                || eviction.getEvictionPolicy() != EvictionPolicy.NONE
                || eviction.getComparator() != null || eviction.getComparatorClassName() != null
                || actual.getNearCacheConfig() != null) {
            throw new DomibusRateLimitException("Rate limiter map [" + expected.getMapName()
                    + "] requires one synchronous backup, no asynchronous backups, no capacity eviction and no near cache");
        }
        if (actual.getTimeToLiveSeconds() != expected.getTimeToLiveSeconds()
                || actual.getMaxIdleSeconds() != expected.getMaxIdleSeconds()) {
            throw new DomibusRateLimitException("Rate limiter map [" + expected.getMapName()
                    + "] already has different expiration settings; all sharing domains must use the same settings");
        }
    }

    protected MapConfig createMapConfig(RateLimiterHazelcastMapConfiguration configuration) {
        MapConfig mapConfig = new MapConfig(configuration.getMapName());
        mapConfig.setBackupCount(configuration.getBackupCount());
        mapConfig.setAsyncBackupCount(0);
        mapConfig.setTimeToLiveSeconds(configuration.getTimeToLiveSeconds());
        mapConfig.setMaxIdleSeconds(configuration.getMaxIdleSeconds());
        mapConfig.setNearCacheConfig(null);

        // Capacity eviction would discard live reservations and give the key fresh quota.
        mapConfig.setEvictionConfig(new EvictionConfig()
                .setEvictionPolicy(EvictionPolicy.NONE)
                .setMaxSizePolicy(MaxSizePolicy.PER_NODE));
        return mapConfig;
    }
}
