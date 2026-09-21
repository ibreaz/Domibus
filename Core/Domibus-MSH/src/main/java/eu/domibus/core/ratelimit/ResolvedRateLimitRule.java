package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitKey;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Runtime pair produced after a configured rule matches a specific request.
 */
public class ResolvedRateLimitRule {

    protected final RateLimitKey key;
    protected final RateLimitConfiguration configuration;

    public ResolvedRateLimitRule(RateLimitKey key, RateLimitConfiguration configuration) {
        this.key = requireNotNull(key, "key");
        this.configuration = requireNotNull(configuration, "configuration");
    }

    public RateLimitKey getKey() {
        return key;
    }

    public RateLimitConfiguration getConfiguration() {
        return configuration;
    }
}
