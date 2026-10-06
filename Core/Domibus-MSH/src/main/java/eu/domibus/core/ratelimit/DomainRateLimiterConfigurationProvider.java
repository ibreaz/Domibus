package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfigurationProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_TTL_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_UNITS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_MAX_BUCKETS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.core.ratelimit.RateLimiterPropertyUtils.parseInteger;
import static eu.domibus.core.ratelimit.RateLimiterPropertyUtils.parseLong;

/**
 * Reads and validates rate limiter properties for one Domibus domain.
 */
public class DomainRateLimiterConfigurationProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomainRateLimiterConfigurationProvider.class);

    protected static final Set<String> BUILT_IN_GLOBAL_RULES = Set.of("submissionGlobal", "sendingGlobal", "receivingGlobal");

    protected final Domain domain;
    protected final DomibusPropertyProvider domibusPropertyProvider;
    protected DomainRateLimiterConfiguration configuration;

    public DomainRateLimiterConfigurationProvider(Domain domain, DomibusPropertyProvider domibusPropertyProvider) {
        this.domain = requireNotNull(domain, "domain");
        this.domibusPropertyProvider = requireNotNull(domibusPropertyProvider, "domibusPropertyProvider");
    }

    public synchronized void init() {
        LOG.info("Initializing rate limiter configuration for domain [{}]", domain);
        configuration = createConfiguration();
    }

    public DomainRateLimiterConfiguration getConfiguration() {
        if (configuration == null) {
            init();
        }
        return configuration;
    }

    protected DomainRateLimiterConfiguration createConfiguration() {
        final boolean enabled = getRequiredBooleanProperty(DOMIBUS_RATE_LIMITER_ENABLED);
        final RateLimiterStorageType storageType = RateLimiterStorageType.fromKey(requireProperty(DOMIBUS_RATE_LIMITER_STORAGE));
        final RateLimiterStorageFailureAction storageFailureAction = RateLimiterStorageFailureAction.fromKey(requireProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION));
        final long acquireTimeoutMillis = getRequiredLongProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS);
        if (!enabled) {
            return new DomainRateLimiterConfiguration(false, storageType, storageFailureAction, acquireTimeoutMillis, List.of());
        }

        final List<RateLimiterRule> rules = createRules(readDefaults());
        if (CollectionUtils.isEmpty(rules)) {
            throw new DomibusRateLimitException("Rate limiter is enabled but no enabled rules were found for domain [" + domain + "]");
        }

        if (storageType == RateLimiterStorageType.HAZELCAST) {
            final RateLimiterHazelcastMapConfiguration mapConfiguration =
                    new RateLimiterHazelcastMapConfigurationProvider(domibusPropertyProvider).getConfiguration(domain);
            rules.forEach(rule -> mapConfiguration.validateRetention(rule.getConfiguration()));
        }

        return new DomainRateLimiterConfiguration(enabled, storageType, storageFailureAction, acquireTimeoutMillis, rules);
    }

    protected RateLimiterDefaults readDefaults() {
        return new RateLimiterDefaults(
                getRequiredIntegerProperty(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY),
                getRequiredCostTypeProperty(DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE),
                getRequiredLongProperty(DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS),
                getRequiredLongProperty(DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS),
                getRequiredIntegerProperty(DOMIBUS_RATE_LIMITER_MAX_BUCKETS),
                getRequiredLongProperty(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_UNITS),
                getRequiredIntegerProperty(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE),
                getRequiredLongProperty(DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_TTL_MILLIS)
        );
    }

    protected List<RateLimiterRule> createRules(RateLimiterDefaults defaults) {
        final List<String> nestedProperties = domibusPropertyProvider.getNestedProperties(domain, DOMIBUS_RATE_LIMITER_RULE);
        final Set<String> ruleNames = getRuleNames(nestedProperties);
        final List<RateLimiterRule> result = new ArrayList<>();

        for (String ruleName : ruleNames) {
            createRule(ruleName, defaults).ifPresent(result::add);
        }
        LOG.debug("Created [{}] enabled rate limiter rules for domain [{}]", result.size(), domain);
        return result;
    }

    protected Set<String> getRuleNames(List<String> nestedProperties) {
        final Set<String> result = new LinkedHashSet<>();
        if (CollectionUtils.isEmpty(nestedProperties)) {
            return result;
        }
        nestedProperties.stream()
                .filter(property -> StringUtils.containsNone(property, "."))
                .forEach(result::add);
        return result;
    }

    protected Optional<RateLimiterRule> createRule(String ruleName, RateLimiterDefaults defaults) {
        final String rulePrefix = DOMIBUS_RATE_LIMITER_RULE + "." + ruleName;
        final String description = getProperty(rulePrefix);
        final boolean enabled = getRequiredBooleanProperty(rulePrefix + ".enabled");
        if (!enabled) {
            return Optional.empty();
        }

        final RateLimitDirection direction = RateLimitDirection.fromKey(requireProperty(rulePrefix + ".direction"));
        final Map<String, String> matchExpression = parseMatchExpression(getProperty(rulePrefix + ".match"), ruleName);
        validateMatchExpression(ruleName, matchExpression);

        final String priorityProperty = rulePrefix + ".priority";
        final String priorityValue = getProperty(priorityProperty);
        // Only an absent override inherits the configured default; an invalid value must fail.
        final int priority = priorityValue == null ? defaults.priority : parseInteger(priorityProperty, priorityValue);

        final RateLimitConfiguration configuration = RateLimitConfiguration.builder()
                .ruleId(ruleName)
                .limit(getRequiredLongProperty(rulePrefix + ".limit"))
                .windowMillis(getLongProperty(rulePrefix + ".window.millis", defaults.windowMillis))
                .bucketMillis(getLongProperty(rulePrefix + ".bucket.millis", defaults.bucketMillis))
                .maxBuckets(defaults.maxBuckets)
                .maxLeaseUnits(getLongProperty(rulePrefix + ".max.lease.units", defaults.maxLeaseUnits))
                .maxLeasePercentage(getIntegerProperty(rulePrefix + ".max.lease.percentage", defaults.maxLeasePercentage))
                .leaseTtlMillis(getLongProperty(rulePrefix + ".lease.ttl.millis", defaults.leaseTtlMillis))
                .costType(getCostTypeProperty(rulePrefix + ".costType", defaults.costType))
                .build();

        return Optional.of(new RateLimiterRule(ruleName, description, true, priority, direction, matchExpression, configuration));
    }

    protected void validateMatchExpression(String ruleName, Map<String, String> matchExpression) {
        final boolean builtInGlobalRule = BUILT_IN_GLOBAL_RULES.contains(ruleName);
        if (builtInGlobalRule && !matchExpression.isEmpty()) {
            throw new DomibusRateLimitException("Built-in global rate limiter rule [" + ruleName + "] must not define a match expression");
        }
        if (!builtInGlobalRule && matchExpression.isEmpty()) {
            throw new DomibusRateLimitException("Rate limiter rule [" + ruleName + "] must define a match expression");
        }
    }

    protected Map<String, String> parseMatchExpression(String value, String ruleName) {
        final Map<String, String> result = new LinkedHashMap<>();
        if (StringUtils.isBlank(value)) {
            LOG.debug("Skip parsing match expression: rule with name [{}] has not value for match expression", ruleName);
            return result;
        }

        final String trimmedValue = value.trim();
        if (!StringUtils.startsWith(trimmedValue, "[") || !StringUtils.endsWith(trimmedValue, "]")) {
            throw new DomibusRateLimitException("Rate limiter rule [" + ruleName + "] has invalid match expression [" + value + "]. Expected format is [key=value|key2=value2]");
        }

        final String content = StringUtils.substringBetween(trimmedValue, "[", "]");
        if (StringUtils.isBlank(content)) {
            throw new DomibusRateLimitException("Rate limiter rule [" + ruleName + "] has an empty match expression");
        }

        for (String token : StringUtils.splitByWholeSeparator(content, "|")) {
            final String[] keyValue = StringUtils.splitByWholeSeparator(token, "=", 2);
            if (keyValue.length != 2 || StringUtils.isBlank(keyValue[0]) || StringUtils.isBlank(keyValue[1])) {
                throw new DomibusRateLimitException("Rate limiter rule [" + ruleName + "] has invalid match entry [" + token + "]");
            }
            result.put(keyValue[0].trim(), keyValue[1].trim());
        }
        return result;
    }

    protected String requireProperty(String propertyName) {
        return RateLimiterPropertyUtils.requireProperty(getProperty(propertyName), propertyName, domain);
    }

    protected String getProperty(String propertyName) {
        return domibusPropertyProvider.getProperty(domain, propertyName);
    }

    protected boolean getBooleanProperty(String propertyName) {
        return BooleanUtils.isTrue(domibusPropertyProvider.getBooleanProperty(domain, propertyName));
    }

    protected boolean getRequiredBooleanProperty(String propertyName) {
        final String value = requireProperty(propertyName);
        final Boolean booleanValue = BooleanUtils.toBooleanObject(value);
        if (booleanValue == null) {
            throw new DomibusRateLimitException("Rate limiter property [" + propertyName + "] must be a boolean value");
        }
        return booleanValue;
    }

    protected long getRequiredLongProperty(String propertyName) {
        return parseLong(propertyName, requireProperty(propertyName));
    }

    protected int getRequiredIntegerProperty(String propertyName) {
        return parseInteger(propertyName, requireProperty(propertyName));
    }

    protected long getLongProperty(String propertyName, long defaultValue) {
        final String value = getProperty(propertyName);
        return StringUtils.isBlank(value) ? defaultValue : parseLong(propertyName, value);
    }

    protected int getIntegerProperty(String propertyName, int defaultValue) {
        final String value = getProperty(propertyName);
        return StringUtils.isBlank(value) ? defaultValue : parseInteger(propertyName, value);
    }

    protected RateLimitCostType getCostTypeProperty(String propertyName, RateLimitCostType defaultValue) {
        final String value = getProperty(propertyName);
        if (StringUtils.isBlank(value)) {
            return defaultValue;
        }
        return parseCostType(propertyName, value);
    }

    protected RateLimitCostType getRequiredCostTypeProperty(String propertyName) {
        return parseCostType(propertyName, requireProperty(propertyName));
    }

    protected RateLimitCostType parseCostType(String propertyName, String value) {
        try {
            return RateLimitCostType.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new DomibusRateLimitException("Unsupported rate limiter cost type [" + value + "] for property [" + propertyName + "]", e);
        }
    }

    protected static class RateLimiterDefaults {
        protected final int priority;
        protected final RateLimitCostType costType;
        protected final long windowMillis;
        protected final long bucketMillis;
        protected final int maxBuckets;
        protected final long maxLeaseUnits;
        protected final int maxLeasePercentage;
        protected final long leaseTtlMillis;

        protected RateLimiterDefaults(int priority,
                                      RateLimitCostType costType,
                                      long windowMillis,
                                      long bucketMillis,
                                      int maxBuckets,
                                      long maxLeaseUnits,
                                      int maxLeasePercentage,
                                      long leaseTtlMillis) {
            this.priority = priority;
            this.costType = costType;
            this.windowMillis = windowMillis;
            this.bucketMillis = bucketMillis;
            this.maxBuckets = maxBuckets;
            this.maxLeaseUnits = maxLeaseUnits;
            this.maxLeasePercentage = maxLeasePercentage;
            this.leaseTtlMillis = leaseTtlMillis;
        }
    }
}
