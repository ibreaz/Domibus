package eu.domibus.core.ratelimit;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.core.property.PropertyChangeNotifierImpl;
import eu.domibus.core.property.listeners.RateLimiterConfigurationChangeListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.core.ratelimit.RateLimiterTestProperties.BLUE;
import static eu.domibus.core.ratelimit.RateLimiterTestProperties.RECEIVING_RULE;
import static eu.domibus.core.ratelimit.RateLimiterTestProperties.RED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Changes rate limiter properties at runtime and delivers the change the way Domibus does, through
 * {@link PropertyChangeNotifierImpl} and {@link RateLimiterConfigurationChangeListener}. The limiter
 * itself is real: configured service, default service and in-memory storage keep their state across
 * the change, so the tests show which reservations and local leases survive it.
 * <p>
 * Unless a test says otherwise, {@code receivingGlobal} leases one unit per acquisition, so every
 * accepted message is reserved in storage and no local units are left over.
 *
 * @author Ionut Breaz
 */
class RateLimiterPropertyChangeIT {

    private static final Map<String, String> ANY_SENDER = Map.of();

    private RateLimiterTestProperties properties;
    private RateLimiterConfigurationChangeListener listener;
    private PropertyChangeNotifierImpl notifier;
    private RateLimiterConfigurationProviderImpl provider;
    private ConfiguredRateLimiterService service;

    @BeforeEach
    void setUp() {
        properties = new RateLimiterTestProperties();
        properties.overrides.setProperty(RECEIVING_RULE + ".max.lease.units", "1");

        DomainService domainService = mock(DomainService.class);
        when(domainService.getDomain(BLUE.getCode())).thenReturn(BLUE);
        when(domainService.getDomain(RED.getCode())).thenReturn(RED);
        provider = properties.configurationProvider();
        listener = new RateLimiterConfigurationChangeListener(domainService, provider);
        notifier = new PropertyChangeNotifierImpl(List.of(listener), List.of(), mock(SignalService.class));
        service = properties.configuredService(provider, new DefaultRateLimiterService(new InMemoryRateLimiterStorage(),
                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L));
    }

    @ParameterizedTest
    @CsvSource({
            "domibus.rateLimiter.enabled, true",
            "domibus.rateLimiter.rule.receivingGlobal.limit, true",
            "domibus.rateLimiter.rule.newRule, true",
            "domibus.rateLimiter.default.priority, true",
            "DOMIBUS.RATELIMITER.RULE.RECEIVINGGLOBAL.LIMIT, true",
            "domibus.dispatcher.timeout, false",
            "domibus.rate.limit, false"
    })
    void listensToEveryRateLimiterPropertyAndNothingElse(String propertyName, boolean handled) {
        assertEquals(handled, listener.handlesProperty(propertyName));
    }

    @Test
    void unrelatedPropertyChangeKeepsTheCachedConfiguration() {
        DomainRateLimiterConfiguration before = provider.getConfiguration(BLUE);

        notifyChange(BLUE, "domibus.dispatcher.timeout", "1000");

        assertSame(before, provider.getConfiguration(BLUE));
    }

    @Test
    void raisedLimitAppliesOnlyAfterNotificationAndKeepsEarlierReservations() {
        setLimit(2);
        consumeAccepted(2);
        assertExhausted();

        properties.overrides.setProperty(RECEIVING_RULE + ".limit", "3");
        assertExhausted();

        notifyChange(BLUE, RECEIVING_RULE + ".limit", "3");

        consumeAccepted(1);
        assertExhausted();
    }

    @Test
    void loweredLimitCountsEarlierReservationsSoNoNewUnitsAreGranted() {
        setLimit(5);
        consumeAccepted(3);

        changeLimit(3);
        assertExhausted();

        changeLimit(4);
        consumeAccepted(1);
        assertExhausted();
    }

    @Test
    void loweredLimitStillHonoursTheLocalLeaseGrantedBeforeTheChange() {
        setLimit(10);
        properties.overrides.setProperty(RECEIVING_RULE + ".max.lease.units", "5");
        properties.overrides.setProperty(RECEIVING_RULE + ".max.lease.percentage", "100");
        RateLimitDecision first = consume().getDecisions().get(0);
        assertEquals(5L, first.getGrantedUnits());
        assertEquals(4L, first.getRemainingLocalUnits());

        changeLimit(2);

        for (int remaining = 3; remaining >= 0; remaining--) {
            RateLimitDecision fromLease = consume().getDecisions().get(0);
            assertEquals(RateLimitOutcome.ACCEPTED, fromLease.getOutcome());
            assertEquals(0L, fromLease.getGrantedUnits(), "Served from the existing lease, not a new grant");
            assertEquals(remaining, fromLease.getRemainingLocalUnits());
        }
        assertExhausted();
    }

    @Test
    void windowChangeStartsAFreshQuotaUnderANewStorageKey() {
        setLimit(1);
        String oldKey = consume().getDecisions().get(0).getStorageKey();
        assertExhausted();

        change(RECEIVING_RULE + ".window.millis", "600000");

        RateLimitDecision fresh = consume().getDecisions().get(0);
        assertEquals(RateLimitOutcome.ACCEPTED, fresh.getOutcome());
        assertNotEquals(oldKey, fresh.getStorageKey());
        assertExhausted();
    }

    @Test
    void priorityChangeKeepsTheStorageKeyAndItsReservations() {
        setLimit(1);
        String key = consume().getDecisions().get(0).getStorageKey();

        change(RECEIVING_RULE + ".priority", "10");

        assertEquals(10, rule(BLUE).getPriority());
        RateLimitDecision afterChange = consume().getDecisions().get(0);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, afterChange.getOutcome());
        assertEquals(key, afterChange.getStorageKey());
    }

    @Test
    void changeInOneDomainDoesNotReloadAnotherDomain() {
        properties.overrides.setProperty("blue." + RECEIVING_RULE + ".limit", "10");
        properties.overrides.setProperty("red." + RECEIVING_RULE + ".limit", "10");
        DomainRateLimiterConfiguration blueBefore = provider.getConfiguration(BLUE);
        DomainRateLimiterConfiguration redBefore = provider.getConfiguration(RED);

        properties.overrides.setProperty("blue." + RECEIVING_RULE + ".limit", "20");
        properties.overrides.setProperty("red." + RECEIVING_RULE + ".limit", "30");
        notifyChange(BLUE, RECEIVING_RULE + ".limit", "20");

        assertNotSame(blueBefore, provider.getConfiguration(BLUE));
        assertEquals(20L, rule(BLUE).getConfiguration().getLimit());
        assertSame(redBefore, provider.getConfiguration(RED), "Red was not notified, so it keeps its cached rules");
        assertEquals(10L, rule(RED).getConfiguration().getLimit());
    }

    @Test
    void enablingAndDisablingTheLimiterAtRuntimeSwitchesEnforcement() {
        properties.overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "false");
        RateLimiterEvaluationResult disabled = consume();
        assertTrue(disabled.isAccepted());
        assertTrue(disabled.getDecisions().isEmpty());

        properties.overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "true");
        notifyChange(BLUE, DOMIBUS_RATE_LIMITER_ENABLED, "true");
        assertEquals(List.of("receivingGlobal"), consume().getDecisions().stream().map(RateLimitDecision::getRuleId).toList());

        properties.overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "false");
        notifyChange(BLUE, DOMIBUS_RATE_LIMITER_ENABLED, "false");
        assertTrue(consume().getDecisions().isEmpty());
    }

    private void setLimit(long limit) {
        properties.overrides.setProperty(RECEIVING_RULE + ".limit", Long.toString(limit));
    }

    private void changeLimit(long limit) {
        change(RECEIVING_RULE + ".limit", Long.toString(limit));
    }

    /** Stores a new value for every domain and notifies the change for blue. */
    private void change(String propertyName, String value) {
        properties.overrides.setProperty(propertyName, value);
        notifyChange(BLUE, propertyName, value);
    }

    /** Notifies a stored change as Domibus does, without broadcasting it to other nodes. */
    private void notifyChange(Domain domain, String propertyName, String value) {
        notifier.signalPropertyValueChanged(domain.getCode(), propertyName, value, false);
    }

    private RateLimiterEvaluationResult consume() {
        return service.tryConsume(BLUE, RateLimitDirection.RECEIVING, ANY_SENDER, 1);
    }

    private void consumeAccepted(int messages) {
        for (int i = 0; i < messages; i++) {
            assertTrue(consume().isAccepted(), "Message " + (i + 1) + " must be accepted");
        }
    }

    private void assertExhausted() {
        RateLimiterEvaluationResult result = consume();
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, result.getRejectedDecision().getOutcome());
    }

    private RateLimiterRule rule(Domain domain) {
        return provider.getConfiguration(domain).getRules().stream()
                .filter(rule -> "receivingGlobal".equals(rule.getRuleName())).findFirst().orElseThrow();
    }
}
