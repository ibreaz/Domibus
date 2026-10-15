package eu.domibus.core.ratelimit;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sends messages that match both a request-count rule and a payload-size rule, configured through the Domibus
 * property provider of the shared test context, and checks what each rule is charged: one unit per message for
 * the first, the payload bytes for the second.
 * The payload size is passed as the request cost, the only size input the service takes.
 * <p>
 * The rule configuration comes from the Spring context, which reloads it on every property change; the limiter
 * service itself is not a Spring bean yet, so it is built here around that configuration with local storage and
 * a fixed clock.
 *
 * @author Ionut Breaz
 */
class RateLimiterRequestCostSpringIT extends AbstractTomcatTestIT {

    private static final Domain DOMAIN = DomainService.DEFAULT_DOMAIN;
    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";
    private static final String PAYLOAD_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingPayload";
    private static final Map<String, String> BLUE_PARTY = Map.of("partyFrom", "domibus-blue");

    @Autowired
    private RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;

    /** Values the shared context had before this test changed them, restored after each test. */
    private final Map<String, String> originalValues = new LinkedHashMap<>();

    @BeforeEach
    void setUp() {
        setRateLimiterProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        // One unit per acquisition, so each message reserves exactly its own cost.
        setRateLimiterProperty(RECEIVING_RULE + ".max.lease.units", "1");
    }

    @AfterEach
    void restoreProperties() {
        // The payload rule did not exist before: it cannot be removed, so it is left disabled.
        if (originalValues.containsKey(PAYLOAD_RULE + ".enabled")) {
            domibusPropertyProvider.setProperty(DOMAIN, PAYLOAD_RULE + ".enabled", "false");
        }
        originalValues.forEach((name, value) -> {
            if (value != null) {
                domibusPropertyProvider.setProperty(DOMAIN, name, value);
            }
        });
        originalValues.clear();
    }

    /**
     * Messages of 2,000 bytes match two rules: receivingGlobal counts messages (limit 3) and receivingPayload counts
     * bytes (limit 1,000,000). Each message must cost 1 unit on receivingGlobal and 2,000 on receivingPayload,
     * so three messages are accepted and the fourth is refused by receivingGlobal while the payload rule has room.
     */
    @Test
    @Disabled("Design doc 4.5.1 requires charging each matching rule according to its own cost type;"
            + " currently every matching rule is charged the same request cost")
    void requestCountRuleChargesOneUnitPerMessageWhateverItsPayloadSize() {
        setRateLimiterProperty(RECEIVING_RULE + ".limit", "3");
        definePayloadRule(1_000_000);
        ConfiguredRateLimiterService service = configuredService();

        for (int message = 1; message <= 3; message++) {
            RateLimiterEvaluationResult result =
                    service.tryConsume(DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 2_000);
            int number = message;
            // Currently fails on message 1: every rule is charged the same 2,000 units, which is more than
            // receivingGlobal's whole limit of 3, so it refuses the message with COST_EXCEEDS_LIMIT.
            assertTrue(result.isAccepted(), () -> "Message " + number + " must be accepted by both rules, "
                    + rejection(result));
            assertEquals(List.of("receivingGlobal", "receivingPayload"), result.getDecisions().stream()
                    .map(RateLimitDecision::getRuleId).sorted().toList());
        }
        RateLimiterEvaluationResult fourth = service.tryConsume(DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 2_000);

        assertFalse(fourth.isAccepted());
        assertEquals("receivingGlobal", fourth.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, fourth.getRejectedDecision().getOutcome());
    }

    /**
     * Only receivingPayload can run out here: its limit is 5,000 bytes, while receivingGlobal allows 1,000 messages.
     * It must be charged exactly the payload size: messages of 2,000, 2,000 and 1,000 bytes fill its limit exactly,
     * and then even a 1-byte message is refused by receivingPayload.
     */
    @Test
    @Disabled("Design doc 4.5.1 requires charging each matching rule according to its own cost type;"
            + " currently every matching rule is charged the same request cost")
    void payloadSizeRuleChargesTheExactPayloadBytes() {
        definePayloadRule(5_000);
        ConfiguredRateLimiterService service = configuredService();

        for (long payloadBytes : new long[]{2_000, 2_000, 1_000}) {
            RateLimiterEvaluationResult result =
                    service.tryConsume(DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, payloadBytes);
            // Currently fails on the first message: receivingGlobal is charged 2,000 units too, more than its whole
            // limit of 1,000, so it refuses the message with COST_EXCEEDS_LIMIT.
            assertTrue(result.isAccepted(), () -> "A message of " + payloadBytes
                    + " bytes must fit in the payload limit, " + rejection(result));
        }
        RateLimiterEvaluationResult oneByteMore = service.tryConsume(DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 1);

        assertFalse(oneByteMore.isAccepted());
        assertEquals("receivingPayload", oneByteMore.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, oneByteMore.getRejectedDecision().getOutcome());
    }

    private String rejection(RateLimiterEvaluationResult result) {
        RateLimitDecision rejected = result.getRejectedDecision();
        return rejected == null ? "it was accepted"
                : "but rule [" + rejected.getRuleId() + "] refused it with [" + rejected.getOutcome() + "]";
    }

    private void definePayloadRule(long limitBytes) {
        setRateLimiterProperty(PAYLOAD_RULE, "Receiving payload quota");
        setRateLimiterProperty(PAYLOAD_RULE + ".enabled", "true");
        setRateLimiterProperty(PAYLOAD_RULE + ".direction", "receiving");
        setRateLimiterProperty(PAYLOAD_RULE + ".match", "[partyFrom=domibus-blue]");
        setRateLimiterProperty(PAYLOAD_RULE + ".costType", "PAYLOAD_SIZE");
        setRateLimiterProperty(PAYLOAD_RULE + ".limit", Long.toString(limitBytes));
        setRateLimiterProperty(PAYLOAD_RULE + ".max.lease.units", "1");
    }

    private void setRateLimiterProperty(String name, String value) {
        originalValues.putIfAbsent(name, domibusPropertyProvider.getProperty(DOMAIN, name));
        domibusPropertyProvider.setProperty(DOMAIN, name, value);
    }

    private ConfiguredRateLimiterService configuredService() {
        return new ConfiguredRateLimiterService(rateLimiterConfigurationProvider,
                new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                        new DefaultRateLimiterService(new InMemoryRateLimiterStorage(),
                                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L))),
                domainContextProvider);
    }
}
