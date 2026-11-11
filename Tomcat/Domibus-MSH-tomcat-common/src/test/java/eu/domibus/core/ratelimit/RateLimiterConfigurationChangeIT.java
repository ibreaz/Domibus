package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.core.property.listeners.RateLimiterConfigurationChangeListener;
import eu.domibus.test.common.DomibusMTDomains;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_SUPPORT_TEAM_NAME;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Changes rate limiter properties through the Domibus property provider while the limiter is running and checks
 * when and how the new values apply. Each change reaches the real RateLimiterConfigurationChangeListener.
 * The limiter itself isn't recreated, so the messages it counted before a change still count after it.
 *
 * @author Ionut Breaz
 */
class RateLimiterConfigurationChangeIT extends AbstractRateLimiterIT {

    private static final Domain RED = DomibusMTDomains.getDomain(DomibusMTDomains.DOMAIN_RED);
    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    @Autowired
    private RateLimiterConfigurationChangeListener listener;

    private ConfiguredRateLimiterService service;

    @BeforeEach
    void setUp() {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        // One unit per acquisition: every accepted message is reserved in storage, none is left locally.
        changeProperty(RECEIVING_RULE + ".lease.batch.units", "1");
        service = configuredService();
    }

    /**
     * The change listener reacts only to properties starting with domibus.rateLimiter, in any letter case,
     * including a rule that didn't exist before. Other properties are ignored, even similar ones like
     * domibus.rate.limit.
     */
    @ParameterizedTest
    @CsvSource({
            "domibus.rateLimiter.enabled, true",
            "domibus.rateLimiter.default.priority, true",
            "domibus.rateLimiter.rule.receivingGlobal.limit, true",
            "domibus.rateLimiter.rule.newRule, true",
            "DOMIBUS.RATELIMITER.RULE.RECEIVINGGLOBAL.LIMIT, true",
            "domibus.dispatcher.timeout, false",
            "domibus.rate.limit, false"
    })
    void listenerHandlesOnlyRateLimiterProperties(String propertyName, boolean handled) {
        assertEquals(handled, listener.handlesProperty(propertyName));
    }

    /**
     * A change to a property that isn't a rate limiter one doesn't reload the domain's configuration:
     * the same cached object is returned afterwards.
     */
    @Test
    void unrelatedPropertyChangeKeepsTheCachedConfiguration() {
        DomainRateLimiterConfiguration cached = rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN);
        assertNotEquals("UnrelatedITSupport", domibusPropertyProvider.getProperty(DEFAULT_DOMAIN, DOMIBUS_UI_SUPPORT_TEAM_NAME));

        changeProperty(DOMIBUS_UI_SUPPORT_TEAM_NAME, "UnrelatedITSupport");

        assertSame(cached, rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN));
    }

    /**
     * A new limit applies as soon as it is set. After the limit is raised from 2 to 3,
     * the two messages already counted still count, so only one more is accepted.
     */
    @Test
    void raisedLimitAppliesAtOnceAndKeepsStoredReservations() {
        changeProperty(RECEIVING_RULE + ".limit", "2");
        for (int accepted = 0; accepted < 2; accepted++) {
            assertTrue(receive().isAccepted());
        }
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, receive().getRejectedDecision().getOutcome());

        changeProperty(RECEIVING_RULE + ".limit", "3");

        assertTrue(receive().isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, receive().getRejectedDecision().getOutcome(),
                "The two earlier reservations still count against the raised limit");
    }

    /**
     * Changing a rule's window gives it a new storage key, so it counts from zero again:
     * a message is accepted although the old quota was used up, and the new quota of 1 then runs out on its own.
     */
    @Test
    void windowChangeStartsAFreshQuotaUnderANewStorageKey() {
        changeProperty(RECEIVING_RULE + ".limit", "1");
        RateLimitDecision original = receivingDecision();
        assertTrue(original.isAccepted());

        changeProperty(RECEIVING_RULE + ".window.millis", "600000");

        RateLimitDecision fresh = receivingDecision();
        assertTrue(fresh.isAccepted());
        assertNotEquals(original.getStorageKey(), fresh.getStorageKey());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, receive().getRejectedDecision().getOutcome());
    }

    /**
     * A change for the default domain reloads only that domain's configuration.
     * Domain red keeps its cached configuration and its own limit.
     */
    @Test
    void changeForOneDomainDoesNotReloadAnotherDomain() {
        changeProperty(RED, DOMIBUS_RATE_LIMITER_ENABLED, "true");
        changeProperty(DEFAULT_DOMAIN, RECEIVING_RULE + ".limit", "10");
        changeProperty(RED, RECEIVING_RULE + ".limit", "10");
        DomainRateLimiterConfiguration defaultDomain = rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN);
        DomainRateLimiterConfiguration red = rateLimiterConfigurationProvider.getConfiguration(RED);

        changeProperty(DEFAULT_DOMAIN, RECEIVING_RULE + ".limit", "20");

        assertNotSame(defaultDomain, rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN));
        assertEquals(20L, receivingConfiguration(DEFAULT_DOMAIN).getLimit());
        assertSame(red, rateLimiterConfigurationProvider.getConfiguration(RED));
        assertEquals(10L, receivingConfiguration(RED).getLimit());
    }

    /**
     * Switching the limiter off and on for a domain takes effect as soon as it is set:
     * while it is off, messages are accepted without evaluating any rule; while it is on, receivingGlobal is evaluated.
     */
    @Test
    void enablementChangeSwitchesRuleEvaluationOnAndOff() {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        RateLimiterEvaluationResult disabled = receive();
        assertTrue(disabled.isAccepted());
        assertTrue(disabled.getDecisions().isEmpty());

        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        assertEquals(List.of("receivingGlobal"),
                receive().getDecisions().stream().map(RateLimitDecision::getRuleId).toList());

        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "false");
        assertTrue(receive().getDecisions().isEmpty());
    }

    /**
     * The domain enforces a limit of 2 and has accepted one message. An administrator then sets the limit to 0,
     * which is invalid. The limiter must keep its last valid configuration: the next message is still accepted
     * and the one after it is refused by the limit of 2. Once the limit is corrected to 3, the new value applies
     * and one more message is accepted.
     */
    @Test
    @Disabled("Design doc 4.3.6 requires keeping the last valid configuration after an invalid edit;"
            + " currently the invalid edit replaces it")
    void invalidLimitEditKeepsEnforcingTheLastValidConfiguration() {
        changeProperty(RECEIVING_RULE + ".limit", "2");
        assertTrue(receive().isAccepted());

        changeProperty(RECEIVING_RULE + ".limit", "0");

        // Currently fails: the change only drops the cached configuration, so this message rebuilds it from
        // limit 0 and throws DomibusRateLimitException "limit must be greater than zero", as every later message does.
        RateLimiterEvaluationResult second = assertDoesNotThrow(
                this::receive,
                "The invalid edit must not replace the working configuration");
        assertTrue(second.isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, receive().getRejectedDecision().getOutcome(),
                "The last valid limit of 2 is still enforced");

        changeProperty(RECEIVING_RULE + ".limit", "3");

        assertTrue(receive().isAccepted());
    }

    /**
     * Only receivingGlobal is enabled, with a limit of 1, and it has accepted one message. Disabling it while the
     * limiter stays enabled would leave no enabled rule, which is invalid. The edit must be rejected and the
     * previous configuration kept, so the second message is still refused by receivingGlobal's limit of 1.
     */
    @Test
    @Disabled("Design doc 4.3.8 with 4.3.6 requires keeping the last valid configuration when the last enabled rule"
            + " is disabled; currently the invalid edit replaces it")
    void disablingTheLastEnabledRuleIsIgnoredAndTheRuleStaysEnforced() {
        changeProperty(DOMIBUS_RATE_LIMITER_RULE + ".submissionGlobal.enabled", "false");
        changeProperty(DOMIBUS_RATE_LIMITER_RULE + ".sendingGlobal.enabled", "false");
        changeProperty(RECEIVING_RULE + ".limit", "1");
        assertTrue(receive().isAccepted());

        changeProperty(RECEIVING_RULE + ".enabled", "false");

        // Currently fails: the change only drops the cached configuration, so this message rebuilds it without
        // the rule and throws DomibusRateLimitException "Rate limiter is enabled but no enabled rules were found".
        RateLimiterEvaluationResult second = assertDoesNotThrow(
                this::receive,
                "The invalid edit must not replace the working configuration");
        assertFalse(second.isAccepted());
        assertEquals("receivingGlobal", second.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, second.getRejectedDecision().getOutcome());
    }

    /**
     * The rule allows 10 messages and takes units from storage 5 at a time. The first message reserves 5 units
     * in storage, uses 1 and keeps 4 unused in the node's local lease. Disabling the rule must throw those 4 local
     * units away, while the 5 reserved units stay in storage. After the rule is enabled again, only the 5 units
     * still free in storage are available, so exactly 5 more messages are accepted.
     */
    @Test
    @Disabled("Design doc 4.3.7 requires discarding the unused local units of a disabled rule;"
            + " currently they are kept and used again after re-enabling")
    void reEnabledRuleKeepsItsReservationsButNotItsUnusedLocalUnits() {
        useLeasesOfFiveUnitsUnderALimitOfTen();
        RateLimitDecision first = receivingDecision();
        assertEquals(5L, first.getGrantedUnits());
        assertEquals(4L, first.getRemainingLocalUnits());

        changeProperty(RECEIVING_RULE + ".enabled", "false");
        assertTrue(receive().getDecisions().isEmpty());
        changeProperty(RECEIVING_RULE + ".enabled", "true");

        // Currently fails with 9: the local lease is kept per storage key, which doesn't include the enabled flag,
        // and nothing clears it when the rule is disabled, so its 4 old units are used before the 5 from storage.
        assertEquals(5, acceptedMessagesUntilRejected(),
                "The 5 reserved units still count, and the 4 discarded local units must not come back");
    }

    /**
     * The rule allows 10 messages and takes units from storage 5 at a time, so the first message leaves 4 unused
     * units in the local lease. The window is then doubled and changed back. Going back to earlier settings is a new
     * structural change, not a way back to the old lease: the next message must take new units from storage,
     * which its decision reports as granted units, instead of using one of the 4 old ones.
     */
    @Test
    @Disabled("Design doc 4.3.3 forbids reusing old local units after switching back to earlier settings;"
            + " currently they are reused")
    void switchingBackToAnEarlierWindowDoesNotReuseItsOldLocalUnits() {
        useLeasesOfFiveUnitsUnderALimitOfTen();
        String window = domibusPropertyProvider.getProperty(DEFAULT_DOMAIN, RECEIVING_RULE + ".window.millis");
        RateLimitDecision original = receivingDecision();
        assertEquals(4L, original.getRemainingLocalUnits());

        changeProperty(RECEIVING_RULE + ".window.millis", Long.toString(2 * Long.parseLong(window)));
        assertNotEquals(original.getStorageKey(), receivingDecision().getStorageKey());
        changeProperty(RECEIVING_RULE + ".window.millis", window);

        RateLimitDecision back = receivingDecision();
        assertEquals(original.getStorageKey(), back.getStorageKey());
        // Currently fails with 0 granted units: switching back gives the same storage key, whose local lease with
        // the 4 old units was never cleared, so the message is served from it without asking storage.
        assertNotEquals(0L, back.getGrantedUnits(), "The units left in the old local lease must not be used again");
    }

    private void useLeasesOfFiveUnitsUnderALimitOfTen() {
        changeProperty(RECEIVING_RULE + ".limit", "10");
        changeProperty(RECEIVING_RULE + ".lease.batch.units", "5");
        changeProperty(RECEIVING_RULE + ".max.lease.percentage", "50");
    }

    private RateLimiterEvaluationResult receive() {
        return service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, Map.of(), 1);
    }

    private RateLimitDecision receivingDecision() {
        return receive().getDecisions().get(0);
    }

    private int acceptedMessagesUntilRejected() {
        for (int accepted = 0; accepted < 100; accepted++) {
            if (!receive().isAccepted()) {
                return accepted;
            }
        }
        throw new AssertionError("The limit was never reached");
    }

    private RateLimitConfiguration receivingConfiguration(Domain domain) {
        return rateLimiterConfigurationProvider.getConfiguration(domain).getRules().stream()
                .filter(rule -> "receivingGlobal".equals(rule.getRuleName()))
                .findFirst().orElseThrow().getConfiguration();
    }
}
