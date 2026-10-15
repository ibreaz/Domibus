package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sends messages that match both a request-count rule and a payload-size rule, configured through the Domibus
 * property provider, and checks what each rule is charged: one unit per message for the first,
 * the payload bytes for the second.
 * The payload size is passed as the request cost, the only size input the service takes.
 *
 * @author Ionut Breaz
 */
class RateLimiterRequestCostSpringIT extends AbstractRateLimiterIT {

    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";
    private static final String PAYLOAD_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingPayload";
    private static final Map<String, String> BLUE_PARTY = Map.of("partyFrom", "domibus-blue");

    @BeforeEach
    void setUp() {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        // One unit per acquisition, so each message reserves exactly its own cost.
        changeProperty(RECEIVING_RULE + ".max.lease.units", "1");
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
        changeProperty(RECEIVING_RULE + ".limit", "3");
        definePayloadRule(1_000_000);
        ConfiguredRateLimiterService service = configuredService();

        for (int message = 1; message <= 3; message++) {
            RateLimiterEvaluationResult result =
                    service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 2_000);
            int number = message;
            // Currently fails on message 1: every rule is charged the same 2,000 units, which is more than
            // receivingGlobal's whole limit of 3, so it refuses the message with COST_EXCEEDS_LIMIT.
            assertTrue(result.isAccepted(), () -> "Message " + number + " must be accepted by both rules, "
                    + rejection(result));
            assertEquals(List.of("receivingGlobal", "receivingPayload"), result.getDecisions().stream()
                    .map(RateLimitDecision::getRuleId).sorted().toList());
        }
        RateLimiterEvaluationResult fourth =
                service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 2_000);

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
                    service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, payloadBytes);
            // Currently fails on the first message: receivingGlobal is charged 2,000 units too, more than its whole
            // limit of 1,000, so it refuses the message with COST_EXCEEDS_LIMIT.
            assertTrue(result.isAccepted(), () -> "A message of " + payloadBytes
                    + " bytes must fit in the payload limit, " + rejection(result));
        }
        RateLimiterEvaluationResult oneByteMore =
                service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, BLUE_PARTY, 1);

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
        changeProperty(PAYLOAD_RULE, "Receiving payload quota");
        changeProperty(PAYLOAD_RULE + ".enabled", "true");
        changeProperty(PAYLOAD_RULE + ".direction", "receiving");
        changeProperty(PAYLOAD_RULE + ".match", "[partyFrom=domibus-blue]");
        changeProperty(PAYLOAD_RULE + ".costType", "PAYLOAD_SIZE");
        changeProperty(PAYLOAD_RULE + ".limit", Long.toString(limitBytes));
        changeProperty(PAYLOAD_RULE + ".max.lease.units", "1");
    }
}
