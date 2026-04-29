package eu.domibus.api.ratelimit;

/**
 * Shared validation helpers for the rate limiter API and core implementation.
 */
public final class RateLimitValidation {

    private RateLimitValidation() {
    }

    public static <T> T requireNotNull(T value, String fieldName) {
        if (value == null) {
            throw new DomibusRateLimitException(fieldName + " is required");
        }
        return value;
    }
}
