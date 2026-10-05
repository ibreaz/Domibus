package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import org.apache.commons.lang3.StringUtils;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNonBlank;

/**
 * Configured admission action for classified storage-availability failures.
 * ALLOW bypasses only the affected rule and continues evaluation. A confirmed quota
 * rejection, configuration error or unclassified exception is never overridden.
 */
public enum RateLimiterStorageFailureAction {
    REJECT,
    ALLOW;

    public static RateLimiterStorageFailureAction fromKey(String key) {
        requireNonBlank(key, "Rate limiter storage failure action");
        for (RateLimiterStorageFailureAction action : values()) {
            if (StringUtils.equalsIgnoreCase(action.name(), key)) {
                return action;
            }
        }
        throw new DomibusRateLimitException("Unsupported rate limiter storage failure action [" + key + "]. Expected REJECT or ALLOW");
    }
}
