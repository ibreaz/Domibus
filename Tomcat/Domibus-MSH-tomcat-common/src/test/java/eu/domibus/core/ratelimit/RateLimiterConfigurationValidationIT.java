package eu.domibus.core.ratelimit;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * Sets invalid rate limiter properties through the Domibus property provider and checks that the configuration
 * is rejected with a clear message. A configuration that fails to load isn't cached, so a corrected value is used
 * as soon as it is set.
 *
 * @author Ionut Breaz
 */
class RateLimiterConfigurationValidationIT extends AbstractRateLimiterIT {

    private static final String SPECIFIC_RULE = DOMIBUS_RATE_LIMITER_RULE + ".specific";

    @BeforeEach
    void setUp() {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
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
        defineSpecificRule(10);
        changeProperty(SPECIFIC_RULE + ".match", match);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN));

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
        defineSpecificRule(10);
        changeProperty(propertyName, value);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN));

        assertTrue(exception.getMessage().contains(message));
    }

    /**
     * An enabled limiter whose rules are all disabled fails the load, instead of silently limiting nothing.
     */
    @Test
    void enabledLimiterRequiresAnEnabledRule() {
        changeProperty(DOMIBUS_RATE_LIMITER_RULE + ".submissionGlobal.enabled", "false");
        changeProperty(DOMIBUS_RATE_LIMITER_RULE + ".sendingGlobal.enabled", "false");
        changeProperty(DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal.enabled", "false");

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN));

        assertTrue(exception.getMessage().contains("Rate limiter is enabled but no enabled rules were found for domain"));
    }

    /**
     * An enabled limiter with no rule defined at all fails the load in the same way. The shipped rules can't be
     * removed from the shared context, so they are hidden instead: the property provider forwards every call to the
     * real one, except the lookup of the rule names, which finds none.
     */
    @Test
    void enabledLimiterRequiresADefinedRule() {
        DomibusPropertyProvider withoutRules = mock(DomibusPropertyProvider.class, delegatesTo(domibusPropertyProvider));
        doReturn(List.of()).when(withoutRules).getNestedProperties(DEFAULT_DOMAIN, DOMIBUS_RATE_LIMITER_RULE);

        DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                () -> new DomainRateLimiterConfigurationProvider(DEFAULT_DOMAIN, withoutRules).getConfiguration());

        assertTrue(exception.getMessage().contains("Rate limiter is enabled but no enabled rules were found for domain"));
    }

    /**
     * A configuration that fails to load isn't cached for the domain, so once the invalid match expression is
     * corrected, the next message is evaluated with the corrected rule.
     */
    @Test
    void failedConfigurationIsNotCachedSoACorrectedValueIsUsed() {
        defineSpecificRule(10);
        changeProperty(SPECIFIC_RULE + ".match", "partyFrom=domibus-blue");
        ConfiguredRateLimiterService service = configuredService();
        Map<String, String> matching = Map.of("partyFrom", "domibus-blue");

        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, matching, 1));
        assertFalse(rateLimiterConfigurationProvider.getDomainProviders().containsKey(DEFAULT_DOMAIN),
                "A configuration that failed to load must not be cached");

        changeProperty(SPECIFIC_RULE + ".match", "[partyFrom=domibus-blue]");
        RateLimiterEvaluationResult result =
                service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, matching, 1);

        assertTrue(result.isAccepted());
        assertEquals(List.of("specific", "receivingGlobal"), result.getDecisions().stream()
                .map(RateLimitDecision::getRuleId).toList());
    }

    private void defineSpecificRule(long limit) {
        changeProperty(SPECIFIC_RULE, "Specific receiving quota");
        changeProperty(SPECIFIC_RULE + ".enabled", "true");
        changeProperty(SPECIFIC_RULE + ".direction", "receiving");
        changeProperty(SPECIFIC_RULE + ".match", "[partyFrom=domibus-blue]");
        changeProperty(SPECIFIC_RULE + ".limit", Long.toString(limit));
    }
}
