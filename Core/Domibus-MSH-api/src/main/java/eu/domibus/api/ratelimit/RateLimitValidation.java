package eu.domibus.api.ratelimit;

import org.apache.commons.lang3.StringUtils;

/**
 * Shared validation helpers for the rate limiter API and core implementation.
 * Invalid values raise {@link DomibusRateLimitException} with the supplied field name.
 */
public final class RateLimitValidation {

    private RateLimitValidation() {
    }

    /**
     * Requires a non-null value and returns it unchanged.
     */
    public static <T> T requireNotNull(T value, String fieldName) {
        if (value == null) {
            throw new DomibusRateLimitException(fieldName + " is required");
        }
        return value;
    }

    /**
     * Rejects null, empty and whitespace-only text without normalizing valid input.
     */
    public static String requireNonBlank(String value, String fieldName) {
        if (StringUtils.isBlank(value)) {
            throw new DomibusRateLimitException(fieldName + " is required");
        }
        return value;
    }

    /**
     * Requires non-blank text and returns it with leading and trailing whitespace trimmed.
     */
    public static String requireText(String value, String fieldName) {
        return requireNonBlank(value, fieldName).trim();
    }

    /**
     * Requires a value strictly greater than zero and returns it unchanged.
     */
    public static long requirePositive(long value, String fieldName) {
        if (value <= 0) {
            throw new DomibusRateLimitException(fieldName + " must be greater than zero");
        }
        return value;
    }

    /**
     * Validates a required boxed integer before unboxing, then requires a positive value.
     */
    public static int requirePositive(Integer value, String fieldName) {
        return (int) requirePositive(requireNotNull(value, fieldName).longValue(), fieldName);
    }

    /**
     * Validates a required boxed integer before unboxing, allowing zero but not negative values.
     */
    public static int requireNonNegative(Integer value, String fieldName) {
        requireNotNull(value, fieldName);
        if (value < 0) {
            throw new DomibusRateLimitException(fieldName + " must not be negative");
        }
        return value;
    }

    /**
     * Requires an integer percentage in the inclusive range 1 to 100.
     */
    public static int requirePercentage(int value, String fieldName) {
        if (value <= 0 || value > 100) {
            throw new DomibusRateLimitException(fieldName + " must be between 1 and 100");
        }
        return value;
    }
}
