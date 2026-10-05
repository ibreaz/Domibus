package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireText;

/**
 * One configured rate limiter rule for a Domibus domain.
 */
public class RateLimiterRule {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(RateLimiterRule.class);

    protected final String ruleName;
    protected final String description;
    protected final boolean enabled;
    protected final int priority;
    protected final RateLimitDirection direction;
    protected final Map<String, String> matchExpression;
    protected final RateLimitConfiguration configuration;

    public RateLimiterRule(String ruleName,
                           String description,
                           boolean enabled,
                           int priority,
                           RateLimitDirection direction,
                           Map<String, String> matchExpression,
                           RateLimitConfiguration configuration) {
        this.ruleName = requireText(ruleName, "ruleName");
        this.description = description;
        this.enabled = enabled;
        this.priority = priority;
        this.direction = requireNotNull(direction, "direction");
        this.matchExpression = Collections.unmodifiableMap(new LinkedHashMap<>(requireNotNull(matchExpression, "matchExpression")));
        this.configuration = requireNotNull(configuration, "configuration");
    }

    public Optional<ResolvedRateLimitRule> resolve(Domain domain, RateLimitDirection requestedDirection, Map<String, String> attributes) {
        if (!matches(requestedDirection, attributes)) {
            return Optional.empty();
        }
        return Optional.of(new ResolvedRateLimitRule(createKey(domain, attributes), configuration));
    }

    public boolean matches(RateLimitDirection requestedDirection, Map<String, String> attributes) {
        if (!enabled || direction != requestedDirection) {
            LOG.debug("Rule [{}] does not match because it is {} or direction [{}] does not match requested direction [{}]",
                    ruleName, enabled ? "enabled" : "disabled", direction, requestedDirection);
            return false;
        }
        if (isGlobal()) {
            return true;
        }

        final Map<String, String> safeAttributes = attributes == null ? Collections.emptyMap() : attributes;
        for (Map.Entry<String, String> entry : matchExpression.entrySet()) {
            if (!StringUtils.equals(entry.getValue(), safeAttributes.get(entry.getKey()))) {
                LOG.debug("Rule [{}] does not match because attribute [{}] value [{}] does not match expected value [{}]",
                        ruleName, entry.getKey(), safeAttributes.get(entry.getKey()), entry.getValue());
                return false;
            }
        }
        return true;
    }

    protected RateLimitKey createKey(Domain domain, Map<String, String> attributes) {
        requireNotNull(domain, "domain");
        if (isGlobal()) {
            return RateLimitKey.global(domain.getCode(), direction);
        }

        final Map<String, String> safeAttributes = attributes == null ? Collections.emptyMap() : attributes;
        final RateLimitKey.Builder builder = RateLimitKey.builder(direction).tenant(domain.getCode());
        for (String matchKey : matchExpression.keySet()) {
            builder.dimension(matchKey, safeAttributes.get(matchKey));
        }
        return builder.build();
    }

    public boolean isGlobal() {
        return matchExpression.isEmpty();
    }

    public String getRuleName() {
        return ruleName;
    }

    public String getDescription() {
        return description;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Evaluation priority; lower values are checked first. This does not form part of the
     * quota identity, so changing priority preserves shared reservations and valid local leases.
     */
    public int getPriority() {
        return priority;
    }

    public RateLimitDirection getDirection() {
        return direction;
    }

    public Map<String, String> getMatchExpression() {
        return matchExpression;
    }

    public RateLimitConfiguration getConfiguration() {
        return configuration;
    }
}
