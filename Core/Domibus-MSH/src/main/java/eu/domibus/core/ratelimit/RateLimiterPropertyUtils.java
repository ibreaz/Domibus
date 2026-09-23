package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.apache.commons.lang3.StringUtils;

/**
 * Shared property validation for rule and Hazelcast map configuration, preserving property context
 * in Domibus exceptions. Defaults and domain-specific lookup remain the responsibility of callers.
 */
public final class RateLimiterPropertyUtils {

    private RateLimiterPropertyUtils() {
    }

    /**
     * Requires a non-blank property value and trims it, identifying the property and domain on failure.
     */
    public static String requireProperty(String value, String propertyName, Domain domain) {
        if (StringUtils.isBlank(value)) {
            throw new DomibusRateLimitException("Rate limiter property [" + propertyName + "] is required for domain [" + domain + "]");
        }
        return value.trim();
    }

    /**
     * Parses a non-null property value as a long, wrapping malformed or overflowing input.
     */
    public static long parseLong(String propertyName, String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new DomibusRateLimitException("Rate limiter property [" + propertyName + "] must be a long value", e);
        }
    }

    /**
     * Parses a non-null property value as an integer, wrapping malformed or overflowing input.
     */
    public static int parseInteger(String propertyName, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new DomibusRateLimitException("Rate limiter property [" + propertyName + "] must be an integer value", e);
        }
    }
}
