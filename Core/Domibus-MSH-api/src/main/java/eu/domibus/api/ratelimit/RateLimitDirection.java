package eu.domibus.api.ratelimit;

/**
 * Rate limiter enforcement point.
 * */
public enum RateLimitDirection {
    SENDING("sending"),
    DISPATCHER("dispatcher"),
    RECEIVING("receiving");

    private final String key;

    RateLimitDirection(String key) {
        this.key = key;
    }

    public String getKey() {
        return key;
    }
}
