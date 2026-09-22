package eu.domibus.api.ratelimit;

import org.apache.commons.lang3.StringUtils;

import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Readable rate limiter key used to locate limiter state.
 */
public class RateLimitKey implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String DEFAULT_TENANT = "default";
    public static final String UNKNOWN_VALUE = "UNKNOWN";

    protected final String tenant;
    protected final RateLimitDirection direction;
    protected final Map<String, String> dimensions;

    protected RateLimitKey(Builder builder) {
        this.tenant = normalize(builder.tenant, DEFAULT_TENANT);
        this.direction = requireNotNull(builder.direction, "direction");
        this.dimensions = Collections.unmodifiableMap(new LinkedHashMap<>(builder.dimensions));
    }

    public static Builder builder(RateLimitDirection direction) {
        return new Builder(direction);
    }

    public static RateLimitKey global(String tenant, RateLimitDirection direction) {
        return builder(direction)
                .tenant(tenant)
                .dimension("global", "true")
                .build();
    }

    public String toStorageKey() {
        StringBuilder result = new StringBuilder();
        result.append("tenant=").append(escapeStorageValue(tenant));
        result.append(";type=rateLimiter");
        result.append(";direction=").append(direction.getKey());

        for (Map.Entry<String, String> entry : dimensions.entrySet()) {
            result.append(";")
                    .append(escapeStorageValue(entry.getKey()))
                    .append("=")
                    .append(escapeStorageValue(entry.getValue()));
        }
        return result.toString();
    }

    /**
     * Builds the full storage key used by rate-limiter storage.
     * <p>
     * The rule identity, window duration, bucket duration, and cost type remain part of the key
     * to separate incompatible accounting configurations. The numeric limit is deliberately excluded:
     * changing the allowance must preserve reservation history and access to unexpired local leases.
     */
    public String toStorageKey(RateLimitConfiguration configuration) {
        requireNotNull(configuration, "configuration");
        return toStorageKey()
                + ";rule=" + escapeStorageValue(configuration.getRuleId())
                + ";windowMillis=" + configuration.getWindowMillis()
                + ";bucketMillis=" + configuration.getBucketMillis()
                + ";costType=" + configuration.getCostType();
    }

    protected static String normalize(String value, String defaultValue) {
        if (StringUtils.isBlank(value)) {
            return defaultValue;
        }
        return value.trim();
    }

    protected static String escapeStorageValue(String value) {
        return normalize(value, UNKNOWN_VALUE)
                .replace("%", "%25")
                .replace(";", "%3B")
                .replace("=", "%3D");
    }

    public String getTenant() {
        return tenant;
    }

    public RateLimitDirection getDirection() {
        return direction;
    }

    public Map<String, String> getDimensions() {
        return dimensions;
    }

    public static class Builder {

        protected String tenant = DEFAULT_TENANT;
        protected final RateLimitDirection direction;
        protected final LinkedHashMap<String, String> dimensions = new LinkedHashMap<>();

        protected Builder(RateLimitDirection direction) {
            this.direction = requireNotNull(direction, "direction");
        }

        public Builder tenant(String tenant) {
            this.tenant = normalize(tenant, DEFAULT_TENANT);
            return this;
        }

        public Builder dimension(String name, String value) {
            final String normalizedName = normalize(name, null);
            if (StringUtils.isBlank(normalizedName)) {
                throw new DomibusRateLimitException("dimension name is required");
            }
            dimensions.put(normalizedName, normalize(value, UNKNOWN_VALUE));
            return this;
        }

        public RateLimitKey build() {
            return new RateLimitKey(this);
        }
    }
}
