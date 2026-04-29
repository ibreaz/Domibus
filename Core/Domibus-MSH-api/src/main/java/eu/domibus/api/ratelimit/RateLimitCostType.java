package eu.domibus.api.ratelimit;

/**
 * The unit consumed by a rate limiter rule.
 * */
public enum RateLimitCostType {
    REQUEST_COUNT,
    PAYLOAD_SIZE
}
