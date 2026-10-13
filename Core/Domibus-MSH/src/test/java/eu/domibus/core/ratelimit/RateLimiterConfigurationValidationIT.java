package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Clock;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static eu.domibus.core.ratelimit.RateLimiterTestProperties.BLUE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Loads invalid rate limiter configurations through the domain configuration cache and checks that each one
 * fails with a Domibus error naming the faulty setting, instead of loading a partial or empty rule set.
 *
 * @author Ionut Breaz
 */
class RateLimiterConfigurationValidationIT {

    private static final String SPECIFIC_RULE = DOMIBUS_RATE_LIMITER_RULE + ".specific";
    private static final String[] SHIPPED_RULES = {"submissionGlobal", "sendingGlobal", "receivingGlobal"};

    private RateLimiterTestProperties properties;
    private RateLimiterConfigurationProviderImpl provider;

    @BeforeEach
    void setUp() {
        properties = new RateLimiterTestProperties();
        properties.defineSpecificRule("specific", 10);
        provider = properties.configurationProvider();
    }

    static Stream<Arguments> invalidConfigurations() {
        return Stream.of(
                invalid("every rule disabled", RateLimiterConfigurationValidationIT::disableAllRules,
                        "Rate limiter is enabled but no enabled rules were found for domain"),
                invalid("no rule defined", RateLimiterConfigurationValidationIT::removeAllRules,
                        "Rate limiter is enabled but no enabled rules were found for domain"),
                invalidMatch("partyFrom=domibus-blue", "has invalid match expression [partyFrom=domibus-blue]"),
                invalidMatch("[partyFrom=domibus-blue", "has invalid match expression [[partyFrom=domibus-blue]"),
                invalidMatch("partyFrom=domibus-blue]", "has invalid match expression [partyFrom=domibus-blue]]"),
                invalidMatch("[]", "has an empty match expression"),
                invalidMatch("[  ]", "has an empty match expression"),
                invalidMatch("[partyFrom]", "has invalid match entry [partyFrom]"),
                invalidMatch("[=domibus-blue]", "has invalid match entry [=domibus-blue]"),
                invalidMatch("[partyFrom= ]", "has invalid match entry [partyFrom= ]"),
                invalidMatch("[partyFrom=domibus-blue|service]", "has invalid match entry [service]"),
                invalid("unknown rule cost type", set(SPECIFIC_RULE + ".costType", "BYTES"),
                        "Unsupported rate limiter cost type [BYTES] for property [" + SPECIFIC_RULE + ".costType]"),
                invalid("unknown default cost type", set(DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE, "BYTES"),
                        "Unsupported rate limiter cost type [BYTES] for property [" + DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE + "]"),
                invalid("unknown storage type", set(DOMIBUS_RATE_LIMITER_STORAGE, "redis"),
                        "Unsupported rate limiter storage type [redis]"),
                invalid("unknown storage failure action", set(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "IGNORE"),
                        "Unsupported rate limiter storage failure action [IGNORE]"),
                invalid("unknown rule direction", set(SPECIFIC_RULE + ".direction", "inbound"),
                        "Unsupported rate limiter direction [inbound]")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidConfigurations")
    void rejectsInvalidConfigurationWithAMessageNamingTheProblem(String description,
                                                                 Consumer<RateLimiterTestProperties> change,
                                                                 String expectedMessage) {
        change.accept(properties);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> provider.getConfiguration(BLUE));

        assertTrue(exception.getMessage().contains(expectedMessage),
                "Expected [" + expectedMessage + "] in [" + exception.getMessage() + "]");
    }

    @Test
    void disabledLimiterNeedsNoEnabledRule() {
        disableAllRules(properties);
        properties.overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");

        DomainRateLimiterConfiguration configuration = provider.getConfiguration(BLUE);

        assertFalse(configuration.isEnabled());
        assertTrue(configuration.getRules().isEmpty());
    }

    @Test
    void storageFailureActionAllowDoesNotBypassAConfigurationError() {
        disableAllRules(properties);
        properties.overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        ConfiguredRateLimiterService service = properties.configuredService(provider,
                new DefaultRateLimiterService(new InMemoryRateLimiterStorage(), Clock.systemUTC(), 1000L));

        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1));
    }

    @Test
    void failedLoadIsNotCachedSoACorrectedValueIsPickedUp() {
        properties.overrides.setProperty(SPECIFIC_RULE + ".match", "partyFrom=domibus-blue");
        assertThrows(DomibusRateLimitException.class, () -> provider.getConfiguration(BLUE));

        properties.overrides.setProperty(SPECIFIC_RULE + ".match", "[partyFrom=domibus-blue]");

        assertTrue(provider.getConfiguration(BLUE).getRules().stream()
                .anyMatch(rule -> "specific".equals(rule.getRuleName())));
    }

    private static Arguments invalid(String description, Consumer<RateLimiterTestProperties> change, String expectedMessage) {
        return arguments(description, change, expectedMessage);
    }

    private static Arguments invalidMatch(String match, String expectedMessage) {
        return invalid("match " + match, set(SPECIFIC_RULE + ".match", match),
                "Rate limiter rule [specific] " + expectedMessage);
    }

    private static Consumer<RateLimiterTestProperties> set(String propertyName, String value) {
        return properties -> properties.overrides.setProperty(propertyName, value);
    }

    private static void disableAllRules(RateLimiterTestProperties properties) {
        for (String rule : SHIPPED_RULES) {
            properties.overrides.setProperty(DOMIBUS_RATE_LIMITER_RULE + "." + rule + ".enabled", "false");
        }
        properties.overrides.setProperty(SPECIFIC_RULE + ".enabled", "false");
    }

    private static void removeAllRules(RateLimiterTestProperties properties) {
        properties.removeShippedRules();
        properties.overrides.stringPropertyNames().stream()
                .filter(name -> name.startsWith(SPECIFIC_RULE))
                .forEach(properties.overrides::remove);
    }
}
