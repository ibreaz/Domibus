package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_MAX_BUCKETS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterConfigurationIT {

    private static final Domain BLUE = new Domain("blue", "Blue");
    private static final Domain RED = new Domain("red", "Red");
    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    private Properties defaults;
    private Properties overrides;
    private DomibusPropertyProvider propertyProvider;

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

        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new PropertiesPropertySource("test-overrides", overrides));
        environment.getPropertySources().addLast(new PropertiesPropertySource("domibus-defaults", defaults));

        PropertyProviderHelper helper = new PropertyProviderHelper(environment);
        NestedPropertiesManager nestedProperties = new NestedPropertiesManager(environment, helper);
        GlobalPropertyMetadataManagerImpl metadata = new GlobalPropertyMetadataManagerImpl(
                List.of(new CorePropertyMetadataManagerImpl()), List.of(), nestedProperties,
                Mappers.getMapper(DomibusPropertyMetadataMapper.class));
        PropertyRetrieveManager retrieval = new PropertyRetrieveManager(environment, metadata, helper, null, null);
        PropertyProviderDispatcher dispatcher = new PropertyProviderDispatcher(metadata, retrieval, null, null, helper);
        // Only unencrypted property reads are exercised; mutation, vault, and application lifecycle are not wired.
        propertyProvider = new DomibusPropertyProviderImpl(metadata, dispatcher,
                new PrimitivePropertyTypesManager(defaults), nestedProperties, environment, helper,
                null, null, null, null, null);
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
                .maxLeaseUnits(10)
                .maxLeasePercentage(10)
                .leaseTtlMillis(5_000)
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
        overrides.setProperty(RECEIVING_RULE + ".max.lease.units", Long.toString(Long.MAX_VALUE));
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", Integer.toString(percentage));

        assertEquals(expectedUnits, receivingConfiguration(BLUE).calculateRequestedUnits(1));
    }

    @ParameterizedTest
    @CsvSource({
            "limit, 0, limit must be greater than zero",
            "limit, -1, limit must be greater than zero",
            "max.lease.units, 0, maxLeaseUnits must be greater than zero",
            "lease.ttl.millis, -1, leaseTtlMillis must be greater than zero",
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
    void preferredLeaseRespectsBatchCapsButCoversTheCurrentRequest(long limit, long maxLeaseUnits,
                                                                 int percentage, long requestCost, long expectedUnits) {
        overrides.setProperty(RECEIVING_RULE + ".limit", Long.toString(limit));
        overrides.setProperty(RECEIVING_RULE + ".max.lease.units", Long.toString(maxLeaseUnits));
        overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", Integer.toString(percentage));

        assertEquals(expectedUnits, receivingConfiguration(BLUE).calculateRequestedUnits(requestCost));
    }

    @Test
    void hazelcastDefaultsRequireOneSynchronousBackup() {
        assertEquals(1, new RateLimiterHazelcastMapConfigurationProvider(propertyProvider)
                .getConfiguration(BLUE).getBackupCount());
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

    private DomainRateLimiterConfiguration configuration(Domain domain) {
        return new DomainRateLimiterConfigurationProvider(domain, propertyProvider).getConfiguration();
    }
}
