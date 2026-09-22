package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.apache.commons.lang3.StringUtils;

/**
 * Configured admission action when rate limiter storage fails.
 * A confirmed quota rejection is never overridden by this action.
 */
public enum RateLimiterStorageFailureAction {
    REJECT,
    ALLOW;

    public static RateLimiterStorageFailureAction fromKey(String key) {
        if (StringUtils.isBlank(key)) {
            throw new DomibusRateLimitException("Rate limiter storage failure action is required");
        }
        for (RateLimiterStorageFailureAction action : values()) {
            if (StringUtils.equalsIgnoreCase(action.name(), key)) {
                return action;
            }
        }
        throw new DomibusRateLimitException("Unsupported rate limiter storage failure action [" + key + "]. Expected REJECT or ALLOW");
    }
}
