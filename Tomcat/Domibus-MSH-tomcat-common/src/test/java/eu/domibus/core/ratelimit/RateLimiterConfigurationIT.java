package eu.domibus.core.ratelimit;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.core.multitenancy.DomainContextProviderImpl;
import eu.domibus.core.property.ComposablePropertyHelper;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManagerImpl;
import eu.domibus.core.property.NestedPropertiesManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.PropertyRetrieveManager;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfigurationProvider;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_BATCH_UNITS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_MAX_BUCKETS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterConfigurationIT extends AbstractTomcatTestIT {

    private static final Domain BLUE = new Domain("blue", "Blue");
    private static final Domain RED = new Domain("red", "Red");
    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    private Properties defaults;
    private Properties overrides;
    private DomibusPropertyProvider propertyProvider;
    private GlobalPropertyMetadataManagerImpl metadata;

    @BeforeEach
    void setUp() throws IOException {
        defaults = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/config/domibus-default.properties")) {
            assertNotNull(input);
            defaults.load(input);
        }
        overrides = new Properties();
        overrides.setProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA, "general");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        configurePropertyProvider();
    }

    private void configurePropertyProvider() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new PropertiesPropertySource("test-overrides", overrides));
        environment.getPropertySources().addLast(new PropertiesPropertySource("domibus-defaults", defaults));

        PropertyProviderHelper helper = new PropertyProviderHelper(environment);
        NestedPropertiesManager nestedProperties = new NestedPropertiesManager(environment, helper);
        ComposablePropertyMetadataResolver composablePropertyMetadataResolver = new ComposablePropertyMetadataResolver();
        ComposablePropertyHelper composablePropertyHelper = new ComposablePropertyHelper(
                nestedProperties, composablePropertyMetadataResolver);
        DomibusPropertyMetadataMapper domibusPropertyMetadataMapper = Mappers.getMapper(DomibusPropertyMetadataMapper.class);
        metadata = new GlobalPropertyMetadataManagerImpl(
                List.of(new CorePropertyMetadataManagerImpl()), List.of(), nestedProperties,
                domibusPropertyMetadataMapper, composablePropertyMetadataResolver, composablePropertyHelper);
        PropertyRetrieveManager retrieval = new PropertyRetrieveManager(environment, metadata, helper, null, null);
        DomibusCacheService domibusCacheService = new DomibusCacheService();
        PropertyProviderDispatcher dispatcher = new PropertyProviderDispatcher(metadata, retrieval, null, helper, domibusCacheService);
        // Only unencrypted property reads are exercised; mutation, vault, and application lifecycle are not wired.
        propertyProvider = new DomibusPropertyProviderImpl(metadata, dispatcher,
                new PrimitivePropertyTypesManager(defaults), nestedProperties, environment, helper,
                null);
    }

    @Test
    void inheritsBucketCeilingFromRealDefaultPropertiesForEveryRule() {
        List<RateLimiterRule> rules = configuration(BLUE).getRules();

        assertFalse(rules.isEmpty());
        for (RateLimiterRule rule : rules) {
            RateLimitConfiguration configuration = rule.getConfiguration();
            assertEquals(10_000, configuration.getMaxBuckets());
            assertEquals(305_000L, configuration.getAccountingHorizonMillis());
            assertEquals(62, configuration.getBucketCount());
        }
    }

    /**
     * Resolves one rule that inherits the domain's bucket duration and another with its own override.
     * Both lease expiries are measured from the grant timestamp inside the bucket.
     */
    @Test
    void leaseExpiryUsesTheInheritedOrOverriddenBucketDuration() {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS, "2000");
        defineSpecificRule("specific", 25);
        overrides.setProperty(RECEIVING_RULE + ".bucket.millis", "1000");

        RateLimitConfiguration inherited = rule(BLUE, "specific").getConfiguration();
        RateLimitConfiguration overridden = receivingConfiguration(BLUE);
        long grantedAtMillis = 1234L;

        assertEquals(3234L, inherited.calculateLeaseExpiryMillis(grantedAtMillis));
        assertEquals(2234L, overridden.calculateLeaseExpiryMillis(grantedAtMillis));
    }

    /** Checks the matched rule's dimensions, window override, and inherited lease batch in its first decision. */
    @Test
    void configuredEvaluationPreservesMatchDimensionsAndRuleWindowOverride() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS, "60000");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS, "1000");
        // Twenty percent of the 25-unit limit is five. A grant of three proves the batch setting took effect.
        overrides.setProperty(DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_BATCH_UNITS, "3");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE, "20");
        String specific = defineSpecificRule("specific", 25);
        overrides.setProperty(specific + ".window.millis", "30000");
        overrides.setProperty(specific + ".match", "[partyFrom=domibus-blue|service=bdx:noprocess|action=TC1Leg1]");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue", "service", "bdx:noprocess", "action", "TC1Leg1"), 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("specific", "receivingGlobal"), result.getDecisions().stream()
                .map(RateLimitDecision::getRuleId).toList());
        RateLimitDecision specificDecision = result.getDecisions().get(0);
        assertEquals("tenant=blue;type=rateLimiter;direction=receiving;partyFrom=domibus-blue;service=bdx:noprocess;action=TC1Leg1"
                + ";rule=specific;windowMillis=30000;bucketMillis=1000;costType=REQUEST_COUNT", specificDecision.getStorageKey());
        assertEquals(3L, specificDecision.getGrantedUnits());
        assertEquals(2L, specificDecision.getRemainingLocalUnits());
    }

    @Test
    void currentDomainOverloadConsumesOneUnitUsingConfiguredLocalStorage() {
        overrides.setProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA, "");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "local");
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        configurePropertyProvider();
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        RateLimiterEvaluationResult accepted = service.tryConsume(RateLimitDirection.RECEIVING, Map.of());

        assertTrue(accepted.isAccepted());
        assertEquals("tenant=default;type=rateLimiter;direction=receiving;global=true;rule=receivingGlobal"
                + ";windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT",
                accepted.getDecisions().get(0).getStorageKey());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED,
                service.tryConsume(RateLimitDirection.RECEIVING, Map.of()).getRejectedDecision().getOutcome());
    }

    @Test
    void disabledLimiterSkipsMalformedRulesAndMissingDimensionsWithoutRegisteredStorage() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        defaults.remove(DOMIBUS_RATE_LIMITER_MAX_BUCKETS);
        String malformed = DOMIBUS_RATE_LIMITER_RULE + ".malformed";
        overrides.setProperty(malformed, "Incomplete enabled rule");
        overrides.setProperty(malformed + ".enabled", "true");
        ConfiguredRateLimiterService service = configuredService(Map.of());

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1);

        assertTrue(result.isAccepted());
        assertTrue(result.getDecisions().isEmpty());
    }

    @Test
    void disabledCustomRuleDoesNotRequireDirectionOrMatchExpression() {
        String disabled = DOMIBUS_RATE_LIMITER_RULE + ".disabled";
        overrides.setProperty(disabled, "Incomplete disabled rule");
        overrides.setProperty(disabled + ".enabled", "false");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("receivingGlobal"), result.getDecisions().stream()
                .map(RateLimitDecision::getRuleId).toList());
    }

    @Test
    void customRuleRequiresMatchExpression() {
        String specific = defineSpecificRule("specific", 25);
        overrides.remove(specific + ".match");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains("must define a match expression"));
    }

    @Test
    void builtInGlobalRuleMustNotHaveMatchExpression() {
        overrides.setProperty(RECEIVING_RULE + ".match", "[partyFrom=domibus-blue]");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains("must not define a match expression"));
    }

    @ParameterizedTest
    @CsvSource({"REJECT, REJECT", "ALLOW, ALLOW", "reject, REJECT", "' allow ', ALLOW"})
    void loadsStorageFailureActionFromRealProperties(String value, RateLimiterStorageFailureAction expected) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, value);

        assertEquals(expected, configuration(BLUE).getStorageFailureAction());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "false", "IGNORE", "", " "})
    void rejectsInvalidStorageFailureActionEvenWhenDisabled(String value) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, value);
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));
    }

    @Test
    void requiresStorageFailureActionWhenNoEffectivePropertyExists() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        defaults.remove(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION);
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION));
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void missingRegisteredStorageServiceIsNotAnAvailabilityFailure(RateLimiterStorageFailureAction action) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        ConfiguredRateLimiterService service = configuredService(Map.of());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains("No rate limiter service configured for storage type [local]"));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "", " ", "abc", "1.5", "9223372036855", "9223372036854775808"})
    void rejectsInvalidAcquisitionTimeoutEvenWhenStorageFailuresAreAllowed(String value) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, value);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    @Test
    void inheritsAcquisitionTimeoutFromRealDefaultProperties() {
        assertEquals(1000L, configuration(BLUE).getAcquireTimeoutMillis());
        assertEquals(1000L, configuration(RED).getAcquireTimeoutMillis());
        assertTrue(metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS).isClusterAware());
    }

    @Test
    void domainAcquisitionTimeoutOverridesDeploymentWithoutAffectingAnotherDomain() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "250");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "40");

        assertEquals(40L, configuration(BLUE).getAcquireTimeoutMillis());
        assertEquals(250L, configuration(RED).getAcquireTimeoutMillis());
    }

    @Test
    void missingAcquisitionTimeoutIsAConfigurationErrorInsteadOfUsingJavaFallback() {
        defaults.remove(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS);

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS));
        assertTrue(failure.getMessage().contains("is required for domain"));
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 9223372036854L})
    void acceptsAcquisitionTimeoutBoundaries(long value) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, " " + value + " ");

        assertEquals(value, configuration(BLUE).getAcquireTimeoutMillis());
    }

    @ParameterizedTest
    @ValueSource(strings = {"tru", "", " "})
    void allowDoesNotBypassMalformedLimiterEnablement(String value) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, value);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_ENABLED));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tru", "", " "})
    void malformedDomainEnablementDoesNotDisableAnotherDomain(String value) {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, value);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        RateLimiterEvaluationResult valid = service.tryConsume(RED, RateLimitDirection.RECEIVING, Map.of(), 1);
        assertTrue(valid.isAccepted());
        assertEquals(1, valid.getDecisions().size());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));
        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_ENABLED));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    @Test
    void missingEnablementIsAConfigurationErrorEvenWhenStorageFailuresAreAllowed() {
        overrides.remove(DOMIBUS_RATE_LIMITER_ENABLED);
        defaults.remove(DOMIBUS_RATE_LIMITER_ENABLED);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_ENABLED));
        assertTrue(failure.getMessage().contains("is required for domain"));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    @Test
    void omittedEnablementOverrideRetainsTheShippedDisabledDefault() {
        overrides.remove(DOMIBUS_RATE_LIMITER_ENABLED);

        assertFalse(configuration(BLUE).isEnabled());
        assertFalse(configuration(RED).isEnabled());
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, true"})
    void validDomainEnablementOverridesDeploymentWithoutAffectingAnotherDomain(boolean deploymentEnabled,
                                                                            boolean domainEnabled) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, Boolean.toString(deploymentEnabled));
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, Boolean.toString(domainEnabled));

        assertEquals(domainEnabled, configuration(BLUE).isEnabled());
        assertEquals(deploymentEnabled, configuration(RED).isEnabled());
    }

    @Test
    void explicitPriorityCanEvaluateGlobalBeforeSpecificRule() {
        String specific = defineSpecificRule("specific", 25);
        overrides.setProperty(specific + ".priority", "100");
        overrides.setProperty(RECEIVING_RULE + ".priority", "10");

        assertEquals(List.of("receivingGlobal", "specific"), resolvedRuleNames(BLUE));
    }

    @Test
    void inheritsPriorityFromRealDefaultsForGlobalAndSpecificRules() {
        defineSpecificRule("specific", 25);

        assertTrue(configuration(BLUE).getRules().stream().allMatch(rule -> rule.getPriority() == 100));
        assertEquals(List.of("specific", "receivingGlobal"), resolvedRuleNames(BLUE));
    }

    @Test
    void domainDefaultAndRulePrioritiesOverrideDeploymentValuesWithoutAffectingOtherDomain() {
        String specific = defineSpecificRule("specific", 25);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY, "200");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY, "20");
        overrides.setProperty(specific + ".priority", "50");
        overrides.setProperty("blue." + specific + ".priority", "30");

        assertEquals(20, rule(BLUE, "receivingGlobal").getPriority());
        assertEquals(30, rule(BLUE, "specific").getPriority());
        assertEquals(200, rule(RED, "receivingGlobal").getPriority());
        assertEquals(50, rule(RED, "specific").getPriority());
        assertEquals(List.of("receivingGlobal", "specific"), resolvedRuleNames(BLUE));
        assertEquals(List.of("specific", "receivingGlobal"), resolvedRuleNames(RED));
    }

    @Test
    void equalPrioritiesUseSpecificityThenNameWithoutComparingLimits() {
        String zulu = defineSpecificRule("zulu", 1);
        defineSpecificRule("alpha", 1000);
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");

        assertEquals(List.of("alpha", "zulu", "receivingGlobal"), resolvedRuleNames(BLUE));

        overrides.setProperty(zulu + ".limit", "2000");
        assertEquals(List.of("alpha", "zulu", "receivingGlobal"), resolvedRuleNames(BLUE));
    }

    @Test
    void priorityComparisonSupportsFullSignedIntegerRangeWithoutOverflow() {
        String early = defineSpecificRule("early", 1000);
        String middle = defineSpecificRule("middle", 1);
        overrides.setProperty(early + ".priority", "  -2147483648  ");
        overrides.setProperty(middle + ".priority", "0");
        overrides.setProperty(RECEIVING_RULE + ".priority", "2147483647");

        assertEquals(List.of("early", "middle", "receivingGlobal"), resolvedRuleNames(BLUE));
    }

    @Test
    void requiresPriorityFromPropertiesInsteadOfUsingJavaDefault() {
        defaults.remove(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1.5", "2147483648", "-2147483649"})
    void rejectsMalformedDefaultPriorityInsteadOfFallingBack(String value) {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY, value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1.5", "2147483648", "-2147483649"})
    void rejectsMalformedRulePriorityInsteadOfInheritingDefault(String value) {
        overrides.setProperty(RECEIVING_RULE + ".priority", value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains(RECEIVING_RULE + ".priority"));
    }

    @Test
    void disabledRuleDoesNotRequireValidPriority() {
        overrides.setProperty(RECEIVING_RULE + ".enabled", "false");
        overrides.setProperty(RECEIVING_RULE + ".priority", "invalid");

        assertTrue(resolvedRuleNames(BLUE).isEmpty());
    }

    @Test
    void priorityPropertiesParticipateInClusterNotifications() {
        assertTrue(metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY).isClusterAware());
        assertTrue(metadata.getPropertyMetadata(RECEIVING_RULE + ".priority").isClusterAware());
        assertTrue(metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE + ".specific.priority").isClusterAware());
    }

    @Test
    void onlyMatchExpressionsUseFreeTextPropertyValidation() {
        assertEquals(DomibusPropertyMetadata.Type.FREE_TEXT,
                metadata.getPropertyMetadata(RECEIVING_RULE + ".match").getTypeAsEnum());
        assertEquals(DomibusPropertyMetadata.Type.FREE_TEXT,
                metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE + ".specific.match").getTypeAsEnum());
        assertEquals(DomibusPropertyMetadata.Type.STRING,
                metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE + ".specific").getTypeAsEnum());
        assertEquals(DomibusPropertyMetadata.Type.STRING,
                metadata.getPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE + ".specific.priority").getTypeAsEnum());
    }

    @ParameterizedTest
    @ValueSource(strings = {"domibus.rateLimiter.default.priority", "domibus.rateLimiter.rule.receivingGlobal.priority"})
    void priorityOnlyReloadPreservesLocalLeaseAndStoredReservations(String propertyName) {
        overrides.setProperty(RECEIVING_RULE + ".limit", "2");
        overrides.setProperty(RECEIVING_RULE + ".lease.batch.units", "2");
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", "100");
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        RateLimiterConfigurationProviderImpl provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC);
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(provider,
                new FixedRateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                        new DefaultRateLimiterService(storage, clock, 1000L))), context);

        RateLimitDecision first = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0);
        assertEquals(2L, first.getGrantedUnits());
        assertEquals(1L, first.getRemainingLocalUnits());

        overrides.setProperty("blue." + propertyName, "10");
        provider.reset(BLUE);
        assertEquals(10, provider.getConfiguration(BLUE).getRules().stream()
                .filter(rule -> "receivingGlobal".equals(rule.getRuleName())).findFirst().orElseThrow().getPriority());

        RateLimitDecision second = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0);
        assertTrue(second.isAccepted());
        assertEquals(first.getStorageKey(), second.getStorageKey());
        assertEquals(0L, second.getGrantedUnits(), "The remaining local token must survive configuration reload");
        assertEquals(0L, second.getRemainingLocalUnits());

        // A separate consumer has no local lease, so its denial proves stored quota was retained too.
        ConfiguredRateLimiterService otherConsumer = new ConfiguredRateLimiterService(provider,
                new FixedRateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                        new DefaultRateLimiterService(storage, clock, 1000L))), context);
        RateLimiterEvaluationResult denied = otherConsumer.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1);
        assertFalse(denied.isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getRejectedDecision().getOutcome());
    }

    @ParameterizedTest
    @CsvSource({"10, false, 2, REJECT", "200, true, 1, REJECT", "10, false, 2, ALLOW", "200, true, 1, ALLOW"})
    void priorityDeterminesWhetherRejectedSpecificTrafficConsumesGlobalQuota(int globalPriority,
                                                                            boolean unrelatedMessageAccepted,
                                                                            int evaluatedRules,
                                                                            RateLimiterStorageFailureAction action) {
        defineSpecificRule("specific", 1);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        overrides.setProperty(RECEIVING_RULE + ".limit", "2");
        overrides.setProperty(RECEIVING_RULE + ".priority", Integer.toString(globalPriority));
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        RateLimiterConfigurationProviderImpl provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(provider,
                new FixedRateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                        new DefaultRateLimiterService(new InMemoryRateLimiterStorage(),
                                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L))), context);
        Map<String, String> matching = Map.of("partyFrom", "domibus-blue");

        assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, matching, 1).isAccepted());
        RateLimiterEvaluationResult denied = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, matching, 1);

        assertFalse(denied.isAccepted());
        assertEquals("specific", denied.getRejectedDecision().getRuleId());
        assertEquals(evaluatedRules, denied.getDecisions().size());
        assertEquals(unrelatedMessageAccepted,
                service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of("partyFrom", "another-party"), 1).isAccepted());
    }

    @ParameterizedTest
    @MethodSource("unclassifiedAcquisitionFailures")
    void storageFailurePolicyDoesNotBypassUnclassifiedErrors(RateLimiterStorageFailureAction action,
                                                           RuntimeException failure) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            throw failure;
        });

        assertSame(failure, assertThrows(failure.getClass(),
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)));
    }

    private static Stream<Arguments> unclassifiedAcquisitionFailures() {
        return Stream.of(RateLimiterStorageFailureAction.values()).flatMap(action -> Stream.of(
                new DomibusRateLimitException("Invalid storage command"),
                new IllegalStateException("Programming error"),
                new com.hazelcast.core.HazelcastException(new IllegalArgumentException("Remote command error")),
                new com.hazelcast.core.HazelcastException(new DomibusRateLimitException("Remote validation error")),
                new com.hazelcast.core.HazelcastException(new IOException("Unknown wrapper")),
                new com.hazelcast.core.HazelcastException(new DomibusRateLimitStorageException("Wrapped failure", null)),
                new CompletionException(new DomibusRateLimitStorageException("Wrapped failure", null)),
                new com.hazelcast.core.HazelcastException(new InterruptedException("Interrupted request")))
                .map(failure -> Arguments.of(action, failure)));
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void storageFailurePolicyDoesNotBypassCancellation(RateLimiterStorageFailureAction action) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        CancellationException cancelled = new CancellationException("Cancelled acquisition");
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            throw cancelled;
        });

        DomibusRateLimitCancellationException failure = assertThrows(DomibusRateLimitCancellationException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));

        assertSame(cancelled, failure.getCause());
    }

    private ConfiguredRateLimiterService configuredService(RateLimiterStorage storage) {
        return configuredService(Map.of(RateLimiterStorageType.LOCAL,
                new DefaultRateLimiterService(storage,
                        Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L)));
    }

    private ConfiguredRateLimiterService configuredService(Map<RateLimiterStorageType, RateLimiterService> services) {
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        ReflectionTestUtils.setField(context, "domibusPropertyProvider", propertyProvider);
        RateLimiterConfigurationProviderImpl provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        return new ConfiguredRateLimiterService(provider, new FixedRateLimiterServiceProvider(services), context);
    }

    @Test
    @Timeout(5)
    void allowSharesOneAcquisitionWaitBudgetAcrossMatchingRules() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "40");
        defineSpecificRule("specific", 10);
        AtomicInteger acquisitions = new AtomicInteger();
        CompletableFuture<RateLimitLeaseResult> outstanding = new CompletableFuture<>();
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            acquisitions.incrementAndGet();
            return outstanding;
        });

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue"), 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("specific", "receivingGlobal"),
                result.getDecisions().stream().map(RateLimitDecision::getRuleId).toList());
        assertTrue(result.getDecisions().stream()
                .allMatch(decision -> decision.getOutcome() == RateLimitOutcome.ALLOWED_UNVERIFIED));
        assertEquals(1, acquisitions.get(), "The later rule must not start a new acquisition after the shared budget expires");
        assertFalse(outstanding.isDone(), "Timing out must not cancel the pending storage acquisition");
    }

    @Test
    @Timeout(5)
    void allowAfterTimeoutStillConsumesValidLocalTokensFromALaterRule() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "40");
        defineSpecificRule("specific", 10);
        overrides.setProperty(RECEIVING_RULE + ".limit", "3");
        overrides.setProperty(RECEIVING_RULE + ".lease.batch.units", "3");
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", "100");
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        CompletableFuture<RateLimitLeaseResult> outstanding = new CompletableFuture<>();
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            if ("specific".equals(configuration.getRuleId())) {
                return outstanding;
            }
            return storage.acquireLeaseAsync(key, configuration, requested, minimum, now);
        });
        RateLimitDecision warmup = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0);
        assertEquals(2L, warmup.getRemainingLocalUnits());

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue"), 1);

        assertTrue(result.isAccepted());
        assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, result.getDecisions().get(0).getOutcome());
        RateLimitDecision laterRule = result.getDecisions().get(1);
        assertEquals(RateLimitOutcome.ACCEPTED, laterRule.getOutcome());
        assertEquals("receivingGlobal", laterRule.getRuleId());
        assertEquals(0L, laterRule.getGrantedUnits());
        assertEquals(1L, laterRule.getRemainingLocalUnits());
        assertFalse(outstanding.isDone());
    }

    /**
     * The specific count rule times out first. A two-byte payload still exceeds the global
     * one-byte allowance and can be rejected without a second acquisition.
     */
    @Test
    @Timeout(5)
    void allowAfterTimeoutDoesNotBypassALaterConfirmedOversizedCostRejection() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "40");
        defineSpecificRule("specific", 10);
        overrides.setProperty(RECEIVING_RULE + ".costType", "PAYLOAD_SIZE");
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        AtomicInteger acquisitions = new AtomicInteger();
        CompletableFuture<RateLimitLeaseResult> outstanding = new CompletableFuture<>();
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            acquisitions.incrementAndGet();
            return outstanding;
        });

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue"), 2);

        assertFalse(result.isAccepted());
        assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, result.getDecisions().get(0).getOutcome());
        assertEquals("receivingGlobal", result.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.COST_EXCEEDS_LIMIT, result.getRejectedDecision().getOutcome());
        assertNull(result.getRejectedDecision().getRetryAfterMillis());
        assertEquals(1, acquisitions.get());
        assertFalse(outstanding.isDone());
    }

    @Test
    void allowRecordsUnverifiedRuleAndConsumesLaterRuleNormally() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        defineSpecificRule("specific", 10);
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        ConfiguredRateLimiterService service = configuredService((key, configuration, requested, minimum, now) -> {
            if ("specific".equals(configuration.getRuleId())) {
                throw unavailable();
            }
            return storage.acquireLeaseAsync(key, configuration, requested, minimum, now);
        });

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue"), 1);

        assertTrue(result.isAccepted());
        assertNull(result.getRejectedDecision());
        assertEquals(List.of(RateLimitOutcome.ALLOWED_UNVERIFIED, RateLimitOutcome.ACCEPTED),
                result.getDecisions().stream().map(RateLimitDecision::getOutcome).toList());
        RateLimitDecision unverified = result.getDecisions().get(0);
        assertTrue(unverified.isAccepted(), "Accepted denotes admission, not verified quota consumption");
        assertEquals("specific", unverified.getRuleId());
        assertEquals(RateLimitKey.builder(RateLimitDirection.RECEIVING).tenant("blue")
                .dimension("partyFrom", "domibus-blue").build().toStorageKey(rule(BLUE, "specific").getConfiguration()),
                unverified.getStorageKey());
        assertEquals(0, unverified.getGrantedUnits());
        assertEquals(0, unverified.getRemainingLocalUnits());
        assertNull(unverified.getRetryAfterMillis());
        assertNull(unverified.getRequestCost());
        assertNull(unverified.getLimit());

        RateLimiterEvaluationResult later = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1);
        assertFalse(later.isAccepted(), "The accepting global rule must have consumed its unit");
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, later.getRejectedDecision().getOutcome());
    }

    /**
     * An unavailable count rule permits evaluation to continue. The byte rule can still reject a
     * one-byte payload after its quota is consumed, or a two-byte payload against its full one-byte allowance.
     */
    @ParameterizedTest
    @CsvSource({"QUOTA_EXHAUSTED, 1", "COST_EXCEEDS_LIMIT, 2"})
    void laterConfirmedRejectionOverridesEarlierUnverifiedAdmission(RateLimitOutcome rejection, long payloadSizeBytes) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        defineSpecificRule("specific", 10);
        overrides.setProperty(RECEIVING_RULE + ".costType", "PAYLOAD_SIZE");
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        ConfiguredRateLimiterService service = configuredService(failingStorage(Map.of("specific", unavailable())));
        if (rejection == RateLimitOutcome.QUOTA_EXHAUSTED) {
            assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).isAccepted());
        }

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING,
                Map.of("partyFrom", "domibus-blue"), payloadSizeBytes);

        assertFalse(result.isAccepted());
        assertEquals(List.of(RateLimitOutcome.ALLOWED_UNVERIFIED, rejection),
                result.getDecisions().stream().map(RateLimitDecision::getOutcome).toList());
        assertSame(result.getDecisions().get(1), result.getRejectedDecision());
        assertEquals("receivingGlobal", result.getRejectedDecision().getRuleId());
        assertNull(result.getDecisions().get(0).getRetryAfterMillis());
    }

    @Test
    void multipleUnverifiedRulesKeepTheirIdentitiesWithoutConsumingOrInventingQuota() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        defineSpecificRule("a", 1);
        defineSpecificRule("b", 1);
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        Map<String, RuntimeException> failures = new HashMap<>(Map.of(
                "a", unavailable(), "b", unavailable(), "receivingGlobal", unavailable()));
        ConfiguredRateLimiterService service = configuredService(failingStorage(failures));
        Map<String, String> attributes = Map.of("partyFrom", "domibus-blue");

        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, attributes, 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("a", "b", "receivingGlobal"),
                result.getDecisions().stream().map(RateLimitDecision::getRuleId).toList());
        assertEquals(3, result.getDecisions().stream().map(RateLimitDecision::getStorageKey).distinct().count());
        for (RateLimitDecision decision : result.getDecisions()) {
            RateLimitDecision restored = org.apache.commons.lang3.SerializationUtils.clone(decision);
            assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, restored.getOutcome());
            assertTrue(restored.isAccepted());
            assertEquals(decision.getRuleId(), restored.getRuleId());
            assertEquals(decision.getStorageKey(), restored.getStorageKey());
            assertEquals(0, restored.getGrantedUnits());
            assertEquals(0, restored.getRemainingLocalUnits());
            assertNull(restored.getRetryAfterMillis());
        }

        failures.clear();
        RateLimiterEvaluationResult recovered = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, attributes, 1);
        assertTrue(recovered.isAccepted(), "Unverified checks must not debit storage or invent a rejection");
        assertTrue(recovered.getDecisions().stream().allMatch(decision -> decision.getOutcome() == RateLimitOutcome.ACCEPTED));
        RateLimiterEvaluationResult exhausted = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, attributes, 1);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getRejectedDecision().getOutcome());
        assertEquals("a", exhausted.getRejectedDecision().getRuleId());
    }

    @Test
    void earlierDebitsRemainAfterBypassAndLaterQuotaRejection() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        defineSpecificRule("aAccepted", 2);
        defineSpecificRule("bFailed", 10);
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        ConfiguredRateLimiterService service = configuredService(failingStorage(Map.of("bFailed", unavailable())));
        assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).isAccepted());
        Map<String, String> attributes = Map.of("partyFrom", "domibus-blue");

        for (int attempt = 0; attempt < 2; attempt++) {
            RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, attributes, 1);
            assertFalse(result.isAccepted());
            assertEquals(List.of(RateLimitOutcome.ACCEPTED, RateLimitOutcome.ALLOWED_UNVERIFIED, RateLimitOutcome.QUOTA_EXHAUSTED),
                    result.getDecisions().stream().map(RateLimitDecision::getOutcome).toList());
        }
        RateLimiterEvaluationResult exhausted = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, attributes, 1);
        assertEquals("aAccepted", exhausted.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getRejectedDecision().getOutcome());
        assertEquals(1, exhausted.getDecisions().size(), "Stop before the failing rule once an earlier rule rejects");
    }

    @Test
    void rejectStopsAtClassifiedFailureWithoutChargingLaterRules() {
        defineSpecificRule("specific", 10);
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        DomibusRateLimitStorageException failure = unavailable();
        ConfiguredRateLimiterService service = configuredService(failingStorage(Map.of("specific", failure)));

        assertSame(failure, assertThrows(DomibusRateLimitStorageException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of("partyFrom", "domibus-blue"), 1)));
        assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).isAccepted(),
                "The later global rule must still have its unit");
    }

    /**
     * Invalid request metadata and malformed configuration raise input errors under either storage failure action.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void invalidInputAndConfigurationAreNotStorageFailures(RateLimiterStorageFailureAction action) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        ConfiguredRateLimiterService service = configuredService(failingStorage(Map.of("receivingGlobal", unavailable())));
        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(null, RateLimitDirection.RECEIVING, Map.of(), 1));
        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, null, Map.of(), 1));
        DomibusRateLimitException invalidSize = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), -1L));
        assertTrue(invalidSize.getMessage().contains("payloadSizeBytes"));
        assertFalse(invalidSize instanceof DomibusRateLimitStorageException);

        overrides.setProperty(RECEIVING_RULE + ".priority", "invalid");
        ConfiguredRateLimiterService invalid = configuredService(new InMemoryRateLimiterStorage());
        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> invalid.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));
        assertTrue(failure.getMessage().contains("priority"));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
    }

    private DomibusRateLimitStorageException unavailable() {
        return new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost"));
    }

    private RateLimiterStorage failingStorage(Map<String, ? extends RuntimeException> failures) {
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        return (key, configuration, requested, minimum, now) -> {
            RuntimeException failure = failures.get(configuration.getRuleId());
            if (failure != null) {
                throw failure;
            }
            return storage.acquireLeaseAsync(key, configuration, requested, minimum, now);
        };
    }

    @Test
    void domainCeilingOverridesDeploymentValueWithoutAffectingAnotherDomain() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_MAX_BUCKETS, "20000");
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_MAX_BUCKETS, "100");

        assertTrue(configuration(BLUE).getRules().stream()
                .allMatch(rule -> rule.getConfiguration().getMaxBuckets() == 100));
        assertTrue(configuration(RED).getRules().stream()
                .allMatch(rule -> rule.getConfiguration().getMaxBuckets() == 20_000));
    }

    @Test
    void ignoresAttemptedRuleLevelCeilingOverride() {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_MAX_BUCKETS, "100");
        overrides.setProperty("blue." + RECEIVING_RULE + ".max.buckets", "1");

        assertEquals(100, receivingConfiguration(BLUE).getMaxBuckets());
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "hazelcast"})
    void rejectsRuleOneBucketAboveDomainCeilingForEitherStorageStrategy(String storage) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, storage);
        overrides.setProperty(RECEIVING_RULE + ".window.millis", "9999");
        overrides.setProperty(RECEIVING_RULE + ".bucket.millis", "1");
        overrides.setProperty(RECEIVING_RULE + ".max.buckets", "20000");

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains("maxBuckets"));
    }

    @Test
    void requiresCeilingWhenNoDefaultDeploymentOrDomainValueExists() {
        defaults.remove(DOMIBUS_RATE_LIMITER_MAX_BUCKETS);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains(DOMIBUS_RATE_LIMITER_MAX_BUCKETS));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "2147483648", "not-a-number", ""})
    void rejectsInvalidDomainCeilingInsteadOfFallingBack(String ceiling) {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_MAX_BUCKETS, ceiling);

        assertThrows(DomibusRateLimitException.class, () -> configuration(BLUE));
    }

    @ParameterizedTest
    @CsvSource({
            "300000, 5000, 10000, 305000, 62",
            "60000, 5000, 10000, 65000, 14",
            "60001, 5000, 10000, 65001, 15",
            "9998, 1, 10000, 9999, 10000",
            "1, 1, 10000, 2, 3",
            "2147483645, 1, 2147483647, 2147483646, 2147483647",
            "4611686018427387904, 4611686018427387903, 10000, 9223372036854775807, 4"
    })
    void validatesDimensionsWithoutAllocatingState(long window, long bucket, int ceiling,
                                                 long expectedHorizon, int expectedCount) {
        overrides.setProperty(RECEIVING_RULE + ".window.millis", Long.toString(window));
        overrides.setProperty(RECEIVING_RULE + ".bucket.millis", Long.toString(bucket));
        overrides.setProperty(DOMIBUS_RATE_LIMITER_MAX_BUCKETS, Integer.toString(ceiling));

        RateLimitConfiguration configuration = receivingConfiguration(BLUE);

        assertEquals(expectedHorizon, configuration.getAccountingHorizonMillis());
        assertEquals(expectedCount, configuration.getBucketCount());
        assertEquals(ceiling, configuration.getMaxBuckets());
    }

    @ParameterizedTest
    @CsvSource({
            "9223372036854775807, 1",
            "9223372036854775807, 9223372036854775807",
            "9223372036854775806, 1",
            "2147483646, 1",
            "0, 1",
            "10, 0",
            "10, 11",
            "-1, 1"
    })
    void rejectsOverflowingOrInvalidDimensionsWithDomibusError(long window, long bucket) {
        overrides.setProperty(RECEIVING_RULE + ".window.millis", Long.toString(window));
        overrides.setProperty(RECEIVING_RULE + ".bucket.millis", Long.toString(bucket));
        overrides.setProperty(DOMIBUS_RATE_LIMITER_MAX_BUCKETS, Integer.toString(Integer.MAX_VALUE));

        assertThrows(DomibusRateLimitException.class, () -> configuration(BLUE));
    }

    @Test
    void builderRequiresExplicitBucketCeiling() {
        assertThrows(DomibusRateLimitException.class, () -> RateLimitConfiguration.builder()
                .ruleId("missing-ceiling")
                .limit(100)
                .windowMillis(60_000)
                .bucketMillis(5_000)
                .leaseBatchUnits(10)
                .maxLeasePercentage(10)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build());
    }

    @Test
    void changingCeilingDoesNotChangeAccountingIdentity() {
        RateLimitConfiguration original = receivingConfiguration(BLUE);
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_MAX_BUCKETS, "20000");
        RateLimitConfiguration updated = receivingConfiguration(BLUE);
        RateLimitKey key = RateLimitKey.global(BLUE.getCode(), RateLimitDirection.RECEIVING);

        assertEquals(key.toStorageKey(original), key.toStorageKey(updated));
    }

    @ParameterizedTest
    @CsvSource({
            "1, 92233720368547758",
            "10, 922337203685477580",
            "99, 9131138316486228048",
            "100, 9223372036854775807"
    })
    void calculatesPercentageLeaseWithoutOverflowForLargestAllowance(int percentage, long expectedUnits) {
        overrides.setProperty(RECEIVING_RULE + ".limit", Long.toString(Long.MAX_VALUE));
        overrides.setProperty(RECEIVING_RULE + ".lease.batch.units", Long.toString(Long.MAX_VALUE));
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", Integer.toString(percentage));

        assertEquals(expectedUnits, receivingConfiguration(BLUE).calculateRequestedUnits(1));
    }

    @ParameterizedTest
    @CsvSource({
            "limit, 0, limit must be greater than zero",
            "limit, -1, limit must be greater than zero",
            "lease.batch.units, 0, leaseBatchUnits must be greater than zero",
            "bucket.millis, -1, bucketMillis must be greater than zero",
            "max.lease.percentage, 0, maxLeasePercentage must be between 1 and 100",
            "max.lease.percentage, -1, maxLeasePercentage must be between 1 and 100",
            "max.lease.percentage, 101, maxLeasePercentage must be between 1 and 100",
            "limit, invalid, must be a long value"
    })
    void rejectsInvalidRuleValuesWithDomibusValidationMessages(String suffix, String value, String message) {
        overrides.setProperty(RECEIVING_RULE + "." + suffix, value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> receivingConfiguration(BLUE));

        assertTrue(exception.getMessage().contains(message));
    }

    @ParameterizedTest
    @CsvSource({
            "1000, 20, 10, 1, 20",
            "1000, 20, 10, 30, 30",
            "50, 20, 10, 1, 5",
            "19, 20, 10, 1, 1",
            "5, 20, 1, 1, 1",
            "5, 20, 100, 6, 6"
    })
    void preferredLeaseRespectsBatchCapsButCoversTheCurrentRequest(long limit, long leaseBatchUnits,
                                                                 int percentage, long requestCost, long expectedUnits) {
        overrides.setProperty(RECEIVING_RULE + ".limit", Long.toString(limit));
        overrides.setProperty(RECEIVING_RULE + ".lease.batch.units", Long.toString(leaseBatchUnits));
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", Integer.toString(percentage));

        assertEquals(expectedUnits, receivingConfiguration(BLUE).calculateRequestedUnits(requestCost));
    }

    @Test
    void inheritsHazelcastMapSettingsFromRealDefaultProperties() {
        RateLimiterHazelcastMapConfiguration configuration = new RateLimiterHazelcastMapConfigurationProvider(propertyProvider)
                .getConfiguration(BLUE);

        assertEquals("domibus.rateLimiter.state", configuration.getMapName());
        assertEquals(3600, configuration.getTimeToLiveSeconds());
        assertEquals(3600, configuration.getMaxIdleSeconds());
        assertEquals(1, configuration.getBackupCount());
    }

    @Test
    void hazelcastRequiresMapNameWhenNoEffectivePropertyExists() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "hazelcast");
        defaults.remove(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME);

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(failure.getMessage().contains(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ttlSeconds", "maxIdleSeconds"})
    void hazelcastRejectsExpirationBeforeFullRetention(String setting) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "hazelcast");
        overrides.setProperty("domibus.rateLimiter.hazelcast.map." + setting, "310");

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains("311"));
    }

    @ParameterizedTest
    @CsvSource({
            "300000, 5000, 311, 311",
            "300001, 5000, 312, 312",
            "100, 100, 2, 2",
            "300000, 5000, 0, 311",
            "300000, 5000, 311, 0",
            "4611686018427387903, 4611686018427387903, 0, 0"
    })
    void acceptsSufficientOrDisabledExpiration(long window, long bucket, int ttl, int idle) {
        configureSingleHazelcastRule(window, bucket);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, Integer.toString(ttl));
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, Integer.toString(idle));

        assertEquals(window, receivingConfiguration(BLUE).getWindowMillis());
    }

    @ParameterizedTest
    @CsvSource({
            "300001, 5000, 311",
            "4611686018427387903, 4611686018427387903, 2147483647"
    })
    void rejectsInsufficientExpirationWithoutArithmeticOverflow(long window, long bucket, int seconds) {
        configureSingleHazelcastRule(window, bucket);
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, Integer.toString(seconds));
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, "0");

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));
        assertTrue(exception.getMessage().contains("ttlSeconds must be 0 or at least"));
    }

    @Test
    void longerDomainRuleCannotUseAnotherDomainsShortRetention() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "hazelcast");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, "311");
        overrides.setProperty("blue." + RECEIVING_RULE + ".window.millis", "600000");

        assertEquals(300_000, receivingConfiguration(RED).getWindowMillis());
        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));
        assertTrue(exception.getMessage().contains("611"));
        assertTrue(exception.getMessage().contains("receivingGlobal"));
    }

    @Test
    void localStrategyDoesNotReadHazelcastPolicy() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "local");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT, "invalid");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, "1");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, "1");

        assertEquals(RateLimiterStorageType.LOCAL, configuration(BLUE).getStorageType());
    }

    @Test
    void legacyEntryCountPropertyIsNotUsedAsALimiterSetting() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "hazelcast");
        overrides.setProperty("domibus.rateLimiter.hazelcast.map.maxEntries", "not-a-number");

        assertEquals(RateLimiterStorageType.HAZELCAST, configuration(BLUE).getStorageType());
        assertFalse(defaults.containsKey("domibus.rateLimiter.hazelcast.map.maxEntries"));
    }

    private void configureSingleHazelcastRule(long window, long bucket) {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE, "hazelcast");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + ".submissionGlobal.enabled", "false");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + ".sendingGlobal.enabled", "false");
        overrides.setProperty(RECEIVING_RULE + ".window.millis", Long.toString(window));
        overrides.setProperty(RECEIVING_RULE + ".bucket.millis", Long.toString(bucket));
    }

    @Test
    void hazelcastConfigurationTrimsTextAndAllowsZeroForNonNegativeSettings() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME, "  limiter-state  ");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, "0");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, "0");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT, "1");

        RateLimiterHazelcastMapConfiguration configuration =
                new RateLimiterHazelcastMapConfigurationProvider(propertyProvider).getConfiguration(BLUE);

        assertEquals("limiter-state", configuration.getMapName());
        assertEquals(0, configuration.getTimeToLiveSeconds());
        assertEquals(0, configuration.getMaxIdleSeconds());
        assertEquals(1, configuration.getBackupCount());
    }

    @ParameterizedTest
    @CsvSource({
            "name, '', is required for domain",
            "ttlSeconds, abc, must be an integer value",
            "ttlSeconds, 2147483648, must be an integer value",
            "ttlSeconds, -1, timeToLiveSeconds must not be negative",
            "maxIdleSeconds, -1, maxIdleSeconds must not be negative",
            "backupCount, -1, backupCount must not be negative",
            "backupCount, 0, backupCount must be 1",
            "backupCount, 2, backupCount must be 1",
            "maxIdleSeconds, 1, maxIdleSeconds must be 0 or at least 2"
    })
    void rejectsInvalidHazelcastPropertiesWithDomibusValidationMessages(String suffix, String value, String message) {
        overrides.setProperty("domibus.rateLimiter.hazelcast.map." + suffix, value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> new RateLimiterHazelcastMapConfigurationProvider(propertyProvider).getConfiguration(BLUE));

        assertTrue(exception.getMessage().contains(message));
    }

    @Test
    void hazelcastBuilderRequiresBoxedSettingsWithoutUnboxingNull() {
        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> RateLimiterHazelcastMapConfiguration.builder().mapName("limiter-state").build());

        assertTrue(exception.getMessage().contains("timeToLiveSeconds is required"));
    }

    private RateLimitConfiguration receivingConfiguration(Domain domain) {
        return configuration(domain).getRules().stream()
                .filter(rule -> "receivingGlobal".equals(rule.getRuleName()))
                .findFirst().orElseThrow().getConfiguration();
    }

    private String defineSpecificRule(String name, long limit) {
        String prefix = DOMIBUS_RATE_LIMITER_RULE + "." + name;
        overrides.setProperty(prefix, "Specific receiving quota");
        overrides.setProperty(prefix + ".enabled", "true");
        overrides.setProperty(prefix + ".direction", "receiving");
        overrides.setProperty(prefix + ".match", "[partyFrom=domibus-blue]");
        overrides.setProperty(prefix + ".limit", Long.toString(limit));
        return prefix;
    }

    private RateLimiterRule rule(Domain domain, String name) {
        return configuration(domain).getRules().stream()
                .filter(rule -> name.equals(rule.getRuleName())).findFirst().orElseThrow();
    }

    private List<String> resolvedRuleNames(Domain domain) {
        return configuration(domain).resolve(domain, RateLimitDirection.RECEIVING, Map.of("partyFrom", "domibus-blue"))
                .stream().map(rule -> rule.getConfiguration().getRuleId()).toList();
    }

    private DomainRateLimiterConfiguration configuration(Domain domain) {
        return new DomainRateLimiterConfigurationProvider(domain, propertyProvider).getConfiguration();
    }
}
