package eu.domibus.api.ratelimit;

import org.apache.commons.lang3.StringUtils;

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
        if (StringUtils.isBlank(key)) {
            throw new DomibusRateLimitException("Rate limiter direction is required");
        }
        for (RateLimitDirection direction : values()) {
            if (StringUtils.equalsIgnoreCase(direction.key, key) || StringUtils.equalsIgnoreCase(direction.name(), key)) {
                return direction;
            }
        }
        throw new DomibusRateLimitException("Unsupported rate limiter direction [" + key + "]");
    }
}
