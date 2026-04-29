package eu.domibus.core.ratelimit.hazelcast;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.apache.commons.lang3.StringUtils;

/**
 * Hazelcast map settings for the rate limiter state map.
 * */
public class RateLimiterHazelcastMapConfiguration {

    public static final String DEFAULT_MAP_NAME = "domibus.rateLimiter.state";
    public static final int DEFAULT_MAX_ENTRIES = 100_000;
    public static final int DEFAULT_TTL_SECONDS = 3_600;
    public static final int DEFAULT_MAX_IDLE_SECONDS = 3_600;
    public static final int DEFAULT_BACKUP_COUNT = 0;

    protected final String mapName;
    protected final int maxEntries;
    protected final int timeToLiveSeconds;
    protected final int maxIdleSeconds;
    protected final int backupCount;

    protected RateLimiterHazelcastMapConfiguration(Builder builder) {
        this.mapName = requireText(builder.mapName, "mapName");
        this.maxEntries = requireNonNegative(builder.maxEntries, "maxEntries");
        this.timeToLiveSeconds = requireNonNegative(builder.timeToLiveSeconds, "timeToLiveSeconds");
        this.maxIdleSeconds = requireNonNegative(builder.maxIdleSeconds, "maxIdleSeconds");
        this.backupCount = requireNonNegative(builder.backupCount, "backupCount");
    }

    public static Builder builder() {
        return new Builder();
    }

    protected static int requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new DomibusRateLimitException(fieldName + " must not be negative");
        }
        return value;
    }

    protected static String requireText(String value, String fieldName) {
        if (StringUtils.isBlank(value)) {
            throw new DomibusRateLimitException(fieldName + " is required");
        }
        return value.trim();
    }

    public String getMapName() {
        return mapName;
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    public int getTimeToLiveSeconds() {
        return timeToLiveSeconds;
    }

    public int getMaxIdleSeconds() {
        return maxIdleSeconds;
    }

    public int getBackupCount() {
        return backupCount;
    }

    public static class Builder {

        protected String mapName = DEFAULT_MAP_NAME;
        protected int maxEntries = DEFAULT_MAX_ENTRIES;
        protected int timeToLiveSeconds = DEFAULT_TTL_SECONDS;
        protected int maxIdleSeconds = DEFAULT_MAX_IDLE_SECONDS;
        protected int backupCount = DEFAULT_BACKUP_COUNT;

        public Builder mapName(String mapName) {
            this.mapName = mapName;
            return this;
        }

        public Builder maxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
            return this;
        }

        public Builder timeToLiveSeconds(int timeToLiveSeconds) {
            this.timeToLiveSeconds = timeToLiveSeconds;
            return this;
        }

        public Builder maxIdleSeconds(int maxIdleSeconds) {
            this.maxIdleSeconds = maxIdleSeconds;
            return this;
        }

        public Builder backupCount(int backupCount) {
            this.backupCount = backupCount;
            return this;
        }

        public RateLimiterHazelcastMapConfiguration build() {
            return new RateLimiterHazelcastMapConfiguration(this);
        }
    }
}
