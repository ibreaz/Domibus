package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.apache.commons.lang3.StringUtils;

/**
 * Configured storage backend for rate limiter reservations.
 */
public enum RateLimiterStorageType {
    LOCAL("local"),
    HAZELCAST("hazelcast");

    private final String key;

    RateLimiterStorageType(String key) {
        this.key = key;
    }

    public String getKey() {
        return key;
    }

    public static RateLimiterStorageType fromKey(String key) {
        if (StringUtils.isBlank(key)) {
            throw new DomibusRateLimitException("Rate limiter storage type is required");
        }
        for (RateLimiterStorageType storageType : values()) {
            if (StringUtils.equalsIgnoreCase(storageType.key, key) || StringUtils.equalsIgnoreCase(storageType.name(), key)) {
                return storageType;
            }
        }
        throw new DomibusRateLimitException("Unsupported rate limiter storage type [" + key + "]");
    }
}
