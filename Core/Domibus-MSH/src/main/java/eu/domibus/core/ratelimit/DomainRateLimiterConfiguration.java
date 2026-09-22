package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.RateLimitDirection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Immutable rate limiter configuration loaded for one Domibus domain.
 */
public class DomainRateLimiterConfiguration {

    protected final boolean enabled;
    protected final RateLimiterStorageType storageType;
    protected final RateLimiterStorageFailureAction storageFailureAction;
    protected final List<RateLimiterRule> rules;

    public DomainRateLimiterConfiguration(boolean enabled,
                                          RateLimiterStorageType storageType,
                                          RateLimiterStorageFailureAction storageFailureAction,
                                          List<RateLimiterRule> rules) {
        this.enabled = enabled;
        this.storageType = requireNotNull(storageType, "storageType");
        this.storageFailureAction = requireNotNull(storageFailureAction, "storageFailureAction");
        this.rules = List.copyOf(requireNotNull(rules, "rules"));
    }

    public List<ResolvedRateLimitRule> resolve(Domain domain, RateLimitDirection direction, Map<String, String> attributes) {
        requireNotNull(domain, "domain");
        requireNotNull(direction, "direction");
        if (!enabled) {
            return List.of();
        }

        final List<ResolvedRateLimitRule> result = new ArrayList<>();
        getRulesInEvaluationOrder().forEach(rule -> rule.resolve(domain, direction, attributes).ifPresent(result::add));
        return result;
    }

    /**
     * Returns the configured rules in a deterministic evaluation order.
     * <p>
     * Non-global rules are evaluated before global rules because they are more specific and
     * usually produce the most useful rejection reason. Rules with a lower configured limit are
     * evaluated first within the same specificity level to prefer earlier rejection by stricter
     * quotas. The rule name is used only as a stable tie-breaker.
     * <p>
     * The ordering does not change the acceptance result: a request must satisfy every matching
     * rule. It only controls which matching rule is checked first and which rejection is reported
     * first when more than one rule would reject the request.
     */
    protected List<RateLimiterRule> getRulesInEvaluationOrder() {
        return rules.stream()
                .sorted(Comparator
                        .comparing(RateLimiterRule::isGlobal)
                        .thenComparing(rule -> rule.getConfiguration().getLimit())
                        .thenComparing(RateLimiterRule::getRuleName))
                .toList();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public RateLimiterStorageType getStorageType() {
        return storageType;
    }

    public RateLimiterStorageFailureAction getStorageFailureAction() {
        return storageFailureAction;
    }

    public List<RateLimiterRule> getRules() {
        return rules;
    }
}
