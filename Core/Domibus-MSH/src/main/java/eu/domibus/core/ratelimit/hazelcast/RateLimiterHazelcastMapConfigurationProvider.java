package eu.domibus.core.ratelimit.hazelcast;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ratelimit.RateLimiterPropertyUtils;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_ENTRIES;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.core.ratelimit.RateLimiterPropertyUtils.parseInteger;

/**
 * Reads the Hazelcast map settings used by the rate limiter from Domibus properties.
 */
@Service
public class RateLimiterHazelcastMapConfigurationProvider {

    protected final DomibusPropertyProvider domibusPropertyProvider;

    public RateLimiterHazelcastMapConfigurationProvider(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = requireNotNull(domibusPropertyProvider, "domibusPropertyProvider");
    }

    public RateLimiterHazelcastMapConfiguration getConfiguration(Domain domain) {
        requireNotNull(domain, "domain");

        return RateLimiterHazelcastMapConfiguration.builder()
                .mapName(requireProperty(domain, DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME))
                .maxEntries(getRequiredIntegerProperty(domain, DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_ENTRIES))
                .timeToLiveSeconds(getRequiredIntegerProperty(domain, DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS))
                .maxIdleSeconds(getRequiredIntegerProperty(domain, DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS))
                .backupCount(getRequiredIntegerProperty(domain, DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT))
                .build();
    }

    protected String requireProperty(Domain domain, String propertyName) {
        return RateLimiterPropertyUtils.requireProperty(domibusPropertyProvider.getProperty(domain, propertyName), propertyName, domain);
    }

    protected int getRequiredIntegerProperty(Domain domain, String propertyName) {
        return parseInteger(propertyName, requireProperty(domain, propertyName));
    }
}
