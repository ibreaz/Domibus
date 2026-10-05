package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainRateLimiterConfigurationProviderTest {

    protected static final Domain DOMAIN = new Domain("blue", "Blue");

    protected DomibusPropertyProvider domibusPropertyProvider;

    protected Map<String, String> properties;

    @BeforeEach
    void setUp() {
        properties = new HashMap<>();
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE, "local");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "REJECT");
        properties.put(DOMIBUS_RATE_LIMITER_MAX_BUCKETS, "10000");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY, "100");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE, "REQUEST_COUNT");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS, "300000");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS, "5000");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_UNITS, "20");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE, "10");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_TTL_MILLIS, "5000");
        domibusPropertyProvider = createDomibusPropertyProvider();
    }

    @Test
    void loadsDomainRulesAndResolvesSpecificRule() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE, "local");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS, "60000");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS, "1000");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_UNITS, "10");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE, "20");
        properties.put(DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_TTL_MILLIS, "500");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal", "Global receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.enabled", "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.direction", "receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.limit", "1000");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction", "Specific receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction.enabled", "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction.direction", "receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction.limit", "25");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction.window.millis", "30000");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingPartyServiceAction.match", "[partyFrom=domibus-blue|service=bdx:noprocess|action=TC1Leg1]");

        DomainRateLimiterConfiguration configuration = createProvider().getConfiguration();
        List<ResolvedRateLimitRule> resolvedRules = configuration.resolve(DOMAIN, RateLimitDirection.RECEIVING, matchingAttributes());

        assertTrue(configuration.isEnabled());
        assertEquals(RateLimiterStorageType.LOCAL, configuration.getStorageType());
        assertEquals(RateLimiterStorageFailureAction.ALLOW, configuration.getStorageFailureAction());
        assertEquals(2, configuration.getRules().size());
        assertEquals(2, resolvedRules.size());
        assertEquals("receivingPartyServiceAction", resolvedRules.get(0).getConfiguration().getRuleId());
        assertEquals(30_000L, resolvedRules.get(0).getConfiguration().getWindowMillis());
        assertEquals("tenant=blue;type=rateLimiter;direction=receiving;partyFrom=domibus-blue;service=bdx:noprocess;action=TC1Leg1", resolvedRules.get(0).getKey().toStorageKey());
        assertEquals("receivingGlobal", resolvedRules.get(1).getConfiguration().getRuleId());
        assertTrue(resolvedRules.stream().allMatch(rule -> rule.getConfiguration().getMaxBuckets() == 10_000));
    }

    @Test
    void customRuleRequiresMatchExpression() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving", "Specific receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving.enabled", "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving.direction", "receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving.limit", "25");

        assertThrows(DomibusRateLimitException.class, () -> createProvider().getConfiguration());
    }

    @Test
    void builtInGlobalRuleMustNotHaveMatchExpression() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal", "Global receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.enabled", "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.direction", "receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.limit", "1000");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.match", "[partyFrom=domibus-blue]");

        assertThrows(DomibusRateLimitException.class, () -> createProvider().getConfiguration());
    }

    @Test
    void disabledRuleDoesNotRequireDirectionOrMatchExpression() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal", "Global receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.enabled", "true");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.direction", "receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.limit", "1000");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving", "Disabled specific receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving.enabled", "false");

        DomainRateLimiterConfiguration configuration = createProvider().getConfiguration();

        assertEquals(1, configuration.getRules().size());
        assertEquals("receivingGlobal", configuration.getRules().get(0).getRuleName());
    }

    @Test
    void disabledRateLimiterDoesNotParseRules() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE, "local");
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving", "Specific receiving");
        properties.put(DOMIBUS_RATE_LIMITER_RULE + ".customReceiving.enabled", "true");

        DomainRateLimiterConfiguration configuration = createProvider().getConfiguration();

        assertFalse(configuration.isEnabled());
        assertEquals(RateLimiterStorageType.LOCAL, configuration.getStorageType());
        assertEquals(RateLimiterStorageFailureAction.ALLOW, configuration.getStorageFailureAction());
        assertTrue(configuration.getRules().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"REJECT, REJECT", "ALLOW, ALLOW", "reject, REJECT", "' allow ', ALLOW"})
    void loadsStorageFailureAction(String value, RateLimiterStorageFailureAction expected) {
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, value);

        assertEquals(expected, createProvider().getConfiguration().getStorageFailureAction());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "false", "IGNORE", "", " "})
    void rejectsInvalidStorageFailureAction(String value) {
        properties.put(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, value);

        assertThrows(DomibusRateLimitException.class, () -> createProvider().getConfiguration());
    }

    @Test
    void requiresStorageFailureActionFromPropertiesInsteadOfUsingJavaDefault() {
        properties.remove(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> createProvider().getConfiguration());

        assertTrue(exception.getMessage().contains(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION));
    }

    @Test
    void requiresBucketCeilingFromPropertiesInsteadOfUsingJavaDefault() {
        properties.put(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        properties.remove(DOMIBUS_RATE_LIMITER_MAX_BUCKETS);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> createProvider().getConfiguration());

        assertTrue(exception.getMessage().contains(DOMIBUS_RATE_LIMITER_MAX_BUCKETS));
    }

    @Test
    void disabledRateLimiterDoesNotRequireBucketDimensions() {
        properties.remove(DOMIBUS_RATE_LIMITER_MAX_BUCKETS);

        assertFalse(createProvider().getConfiguration().isEnabled());
    }

    protected DomainRateLimiterConfigurationProvider createProvider() {
        return new DomainRateLimiterConfigurationProvider(DOMAIN, domibusPropertyProvider);
    }

    protected List<String> nestedRuleProperties() {
        String prefix = DOMIBUS_RATE_LIMITER_RULE + ".";
        return properties.keySet().stream()
                .filter(property -> property.startsWith(prefix))
                .map(property -> property.substring(prefix.length()))
                .toList();
    }

    protected DomibusPropertyProvider createDomibusPropertyProvider() {
        return (DomibusPropertyProvider) Proxy.newProxyInstance(
                DomibusPropertyProvider.class.getClassLoader(),
                new Class[]{DomibusPropertyProvider.class},
                (proxy, method, args) -> {
                    if ("getProperty".equals(method.getName()) && args.length == 2) {
                        return properties.get(args[1]);
                    }
                    if ("getBooleanProperty".equals(method.getName()) && args.length == 2) {
                        return Boolean.valueOf(properties.get(args[1]));
                    }
                    if ("getNestedProperties".equals(method.getName()) && args.length == 2) {
                        return nestedRuleProperties();
                    }
                    throw new UnsupportedOperationException("Unexpected DomibusPropertyProvider method: " + method.getName());
                });
    }

    protected Map<String, String> matchingAttributes() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("partyFrom", "domibus-blue");
        result.put("service", "bdx:noprocess");
        result.put("action", "TC1Leg1");
        return result;
    }
}
