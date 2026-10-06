package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitDirection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Immutable rate limiter configuration loaded for one Domibus domain.
 */
public class DomainRateLimiterConfiguration {

    protected final boolean enabled;
    protected final RateLimiterStorageType storageType;
    protected final RateLimiterStorageFailureAction storageFailureAction;
    protected final long acquireTimeoutMillis;
    protected final List<RateLimiterRule> rules;

    public DomainRateLimiterConfiguration(boolean enabled,
                                          RateLimiterStorageType storageType,
                                          RateLimiterStorageFailureAction storageFailureAction,
                                          long acquireTimeoutMillis,
                                          List<RateLimiterRule> rules) {
        this.enabled = enabled;
        this.storageType = requireNotNull(storageType, "storageType");
        this.storageFailureAction = requireNotNull(storageFailureAction, "storageFailureAction");
        if (acquireTimeoutMillis <= 0 || acquireTimeoutMillis > Long.MAX_VALUE / 1_000_000L) {
            throw new DomibusRateLimitException("Rate limiter property [" + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS
                    + "] must be positive and representable in nanoseconds");
        }
        this.acquireTimeoutMillis = acquireTimeoutMillis;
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
     * Lower priority values are evaluated first. At equal priority, non-global rules precede
     * global rules, then rule name provides a stable alphabetical tie-breaker. Numeric quota
     * limits do not affect ordering because different windows or cost types are not comparable.
     * <p>
     * Evaluation stops at the first rejection without refunding earlier consumption. Ordering
     * therefore affects which quotas are charged and the capacity available to later requests,
     * not just which rejection is reported. A global rule with a lower priority value can run
     * before a specific rule and remain charged even if that specific rule subsequently rejects.
     */
    protected List<RateLimiterRule> getRulesInEvaluationOrder() {
        return rules.stream()
                .sorted(Comparator
                        .comparingInt(RateLimiterRule::getPriority)
                        .thenComparing(RateLimiterRule::isGlobal)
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

    /**
     * Returns the total acquisition-wait budget shared by all rules in one evaluation.
     */
    public long getAcquireTimeoutMillis() {
        return acquireTimeoutMillis;
    }

    public List<RateLimiterRule> getRules() {
        return rules;
    }
}
