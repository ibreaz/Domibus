package eu.domibus.api.ratelimit;

import org.apache.commons.lang3.StringUtils;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNonBlank;

/**
 * Rate limiter enforcement point.
 */
public enum RateLimitDirection {
    SUBMISSION("submission"),
    SENDING("sending"),
    RECEIVING("receiving");

    private final String key;

    RateLimitDirection(String key) {
        this.key = key;
    }

    public String getKey() {
        return key;
    }

    public static RateLimitDirection fromKey(String key) {
        requireNonBlank(key, "Rate limiter direction");
        for (RateLimitDirection direction : values()) {
            if (StringUtils.equalsIgnoreCase(direction.key, key) || StringUtils.equalsIgnoreCase(direction.name(), key)) {
                return direction;
            }
        }
        throw new DomibusRateLimitException("Unsupported rate limiter direction [" + key + "]");
    }
}
