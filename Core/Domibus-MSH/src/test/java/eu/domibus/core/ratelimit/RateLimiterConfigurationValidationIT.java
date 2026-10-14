package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.core.multitenancy.DomainContextProviderImpl;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManagerImpl;
import eu.domibus.core.property.NestedPropertiesManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.PropertyRetrieveManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Loads invalid rate limiter properties and checks that the configuration is rejected with a clear message.
 * The properties are read the same way Domibus reads them, starting from the shipped domibus-default.properties.
 * A configuration that fails to load isn't cached, so a corrected value is used as soon as it is set.
 *
 * @author Ionut Breaz
 */
class RateLimiterConfigurationValidationIT {

    private static final Domain BLUE = new Domain("blue", "Blue");
    private static final String SPECIFIC_RULE = DOMIBUS_RATE_LIMITER_RULE + ".specific";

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

    /**
     * Each malformed match expression (missing brackets, empty, an entry without key or value) fails the load
     * with a message naming the rule and the problem. The valid format is [key=value|key2=value2].
     */
    @ParameterizedTest
    @CsvSource({
            "partyFrom=domibus-blue, has invalid match expression",
            "[partyFrom=domibus-blue, has invalid match expression",
            "partyFrom=domibus-blue], has invalid match expression",
            "[], has an empty match expression",
            "'[  ]', has an empty match expression",
            "[partyFrom], has invalid match entry [partyFrom]",
            "[=domibus-blue], has invalid match entry [=domibus-blue]",
            "'[partyFrom= ]', has invalid match entry [partyFrom= ]",
            "[partyFrom=domibus-blue|service], has invalid match entry [service]"
    })
    void rejectsMalformedMatchExpressionsWithDomibusValidationMessages(String match, String message) {
        defineSpecificRule("specific", 10);
        overrides.setProperty(SPECIFIC_RULE + ".match", match);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains("Rate limiter rule [specific] " + message));
    }

    /**
     * Values the code doesn't support yet (redis storage, BYTES cost type, inbound direction) fail the load
     * with a message naming the value and, for the cost type, the property.
     */
    @ParameterizedTest
    @CsvSource({
            "domibus.rateLimiter.storage, redis, Unsupported rate limiter storage type [redis]",
            "domibus.rateLimiter.default.costType, BYTES, Unsupported rate limiter cost type [BYTES] for property [domibus.rateLimiter.default.costType]",
            "domibus.rateLimiter.rule.specific.costType, BYTES, Unsupported rate limiter cost type [BYTES] for property [domibus.rateLimiter.rule.specific.costType]",
            "domibus.rateLimiter.rule.specific.direction, inbound, Unsupported rate limiter direction [inbound]"
    })
    void rejectsUnsupportedValuesWithDomibusValidationMessages(String propertyName, String value, String message) {
        defineSpecificRule("specific", 10);
        overrides.setProperty(propertyName, value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains(message));
    }

    /**
     * An enabled limiter whose rules are all disabled fails the load, instead of silently limiting nothing.
     */
    @Test
    void enabledLimiterRequiresAnEnabledRule() {
        disableShippedRules();

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains("Rate limiter is enabled but no enabled rules were found for domain"));
    }

    /**
     * An enabled limiter with no rule defined at all fails the load in the same way.
     */
    @Test
    void enabledLimiterRequiresADefinedRule() {
        defaults.stringPropertyNames().stream()
                .filter(name -> name.startsWith(DOMIBUS_RATE_LIMITER_RULE + "."))
                .forEach(defaults::remove);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> configuration(BLUE));

        assertTrue(exception.getMessage().contains("Rate limiter is enabled but no enabled rules were found for domain"));
    }

    /**
     * A configuration that fails to load isn't cached: once the invalid match expression is corrected,
     * the next message is evaluated with the corrected rule, without any change notification.
     */
    @Test
    void failedConfigurationIsNotCachedSoACorrectedValueIsUsed() {
        String specific = defineSpecificRule("specific", 10);
        overrides.setProperty(specific + ".match", "partyFrom=domibus-blue");
        ConfiguredRateLimiterService service = configuredService(new InMemoryRateLimiterStorage());
        Map<String, String> matching = Map.of("partyFrom", "domibus-blue");

        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, matching, 1));

        overrides.setProperty(specific + ".match", "[partyFrom=domibus-blue]");
        RateLimiterEvaluationResult result = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, matching, 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("specific", "receivingGlobal"), result.getDecisions().stream()
                .map(RateLimitDecision::getRuleId).toList());
    }

    private void disableShippedRules() {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + ".submissionGlobal.enabled", "false");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + ".sendingGlobal.enabled", "false");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.enabled", "false");
    }

    private ConfiguredRateLimiterService configuredService(RateLimiterStorage storage) {
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        ReflectionTestUtils.setField(context, "domibusPropertyProvider", propertyProvider);
        RateLimiterConfigurationProviderImpl provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        return new ConfiguredRateLimiterService(provider, new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                new DefaultRateLimiterService(storage,
                        Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L))), context);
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

    private DomainRateLimiterConfiguration configuration(Domain domain) {
        return new DomainRateLimiterConfigurationProvider(domain, propertyProvider).getConfiguration();
    }
}
