package eu.domibus.core.ratelimit.hazelcast;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_ENTRIES;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RateLimiterHazelcastMapConfigurationProviderTest {

    protected static final Domain DOMAIN = new Domain("blue", "Blue");

    protected Map<String, String> properties;
    protected RateLimiterHazelcastMapConfigurationProvider provider;

    @BeforeEach
    void setUp() {
        properties = new HashMap<>();
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME, "domibus.rateLimiter.state");
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_ENTRIES, "100000");
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, "3600");
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, "3600");
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT, "0");
        provider = new RateLimiterHazelcastMapConfigurationProvider(createDomibusPropertyProvider());
    }

    @Test
    void readsHazelcastMapConfigurationFromDomibusProperties() {
        RateLimiterHazelcastMapConfiguration configuration = provider.getConfiguration(DOMAIN);

        assertEquals("domibus.rateLimiter.state", configuration.getMapName());
        assertEquals(100_000, configuration.getMaxEntries());
        assertEquals(3_600, configuration.getTimeToLiveSeconds());
        assertEquals(3_600, configuration.getMaxIdleSeconds());
        assertEquals(0, configuration.getBackupCount());
    }

    @Test
    void requiresHazelcastMapConfigurationProperties() {
        properties.remove(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME);

        assertThrows(DomibusRateLimitException.class, () -> provider.getConfiguration(DOMAIN));
    }

    @Test
    void rejectsInvalidHazelcastMapConfigurationProperties() {
        properties.put(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_ENTRIES, "abc");

        assertThrows(DomibusRateLimitException.class, () -> provider.getConfiguration(DOMAIN));
    }

    protected DomibusPropertyProvider createDomibusPropertyProvider() {
        return (DomibusPropertyProvider) Proxy.newProxyInstance(
                DomibusPropertyProvider.class.getClassLoader(),
                new Class[]{DomibusPropertyProvider.class},
                (proxy, method, args) -> {
                    if ("getProperty".equals(method.getName()) && args.length == 2) {
                        return properties.get(args[1]);
                    }
                    throw new UnsupportedOperationException("Unexpected DomibusPropertyProvider method: " + method.getName());
                });
    }
}
