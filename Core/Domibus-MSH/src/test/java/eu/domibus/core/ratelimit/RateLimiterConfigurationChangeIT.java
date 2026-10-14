package eu.domibus.core.ratelimit;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.core.multitenancy.DomainContextProviderImpl;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManagerImpl;
import eu.domibus.core.property.NestedPropertiesManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyChangeNotifierImpl;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.PropertyRetrieveManager;
import eu.domibus.core.property.listeners.RateLimiterConfigurationChangeListener;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Changes rate limiter properties while the limiter is running and checks when and how the new values apply.
 * Each change goes through the real PropertyChangeNotifierImpl and RateLimiterConfigurationChangeListener.
 * The limiter itself isn't recreated, so the messages it counted before a change still count after it.
 *
 * @author Ionut Breaz
 */
class RateLimiterConfigurationChangeIT {

    private static final Domain BLUE = new Domain("blue", "Blue");
    private static final Domain RED = new Domain("red", "Red");
    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    private Properties defaults;
    private Properties overrides;
    private DomibusPropertyProvider propertyProvider;
    private RateLimiterConfigurationProviderImpl provider;
    private RateLimiterConfigurationChangeListener listener;
    private PropertyChangeNotifierImpl notifier;
    private ConfiguredRateLimiterService service;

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
        // One unit per acquisition: every accepted message is reserved in storage, none is left locally.
        overrides.setProperty(RECEIVING_RULE + ".max.lease.units", "1");
        configurePropertyProvider();

        DomainContextProviderImpl context = new DomainContextProviderImpl();
        ReflectionTestUtils.setField(context, "domibusPropertyProvider", propertyProvider);
        provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        service = new ConfiguredRateLimiterService(provider,
                new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL,
                        new DefaultRateLimiterService(new InMemoryRateLimiterStorage(),
                                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 1000L))), context);
        DomainService domainService = mock(DomainService.class);
        when(domainService.getDomain("blue")).thenReturn(BLUE);
        when(domainService.getDomain("red")).thenReturn(RED);
        listener = new RateLimiterConfigurationChangeListener(domainService, provider);
        notifier = new PropertyChangeNotifierImpl(List.of(listener), List.of(), mock(SignalService.class));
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
        DomainRateLimiterConfiguration cached = provider.getConfiguration(BLUE);

        notifier.signalPropertyValueChanged("blue", "domibus.dispatcher.timeout", "1000", false);

        assertSame(cached, provider.getConfiguration(BLUE));
    }

    /**
     * A new limit is used only once the change is notified; until then the cached configuration applies.
     * After the limit is raised from 2 to 3, the two messages already counted still count,
     * so only one more is accepted.
     */
    @Test
    void raisedLimitAppliesAfterTheChangeNotificationAndKeepsStoredReservations() {
        overrides.setProperty(RECEIVING_RULE + ".limit", "2");
        for (int accepted = 0; accepted < 2; accepted++) {
            assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).isAccepted());
        }
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getRejectedDecision().getOutcome());

        overrides.setProperty(RECEIVING_RULE + ".limit", "3");
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getRejectedDecision().getOutcome(), "The cached configuration applies until the change is notified");

        notifier.signalPropertyValueChanged("blue", RECEIVING_RULE + ".limit", "3", false);

        assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getRejectedDecision().getOutcome(), "The two earlier reservations still count against the raised limit");
    }

    /**
     * Changing a rule's window gives it a new storage key, so it counts from zero again:
     * a message is accepted although the old quota was used up, and the new quota of 1 then runs out on its own.
     */
    @Test
    void windowChangeStartsAFreshQuotaUnderANewStorageKey() {
        overrides.setProperty(RECEIVING_RULE + ".limit", "1");
        RateLimitDecision original = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0);
        assertTrue(original.isAccepted());

        overrides.setProperty(RECEIVING_RULE + ".window.millis", "600000");
        notifier.signalPropertyValueChanged("blue", RECEIVING_RULE + ".window.millis", "600000", false);

        RateLimitDecision fresh = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0);
        assertTrue(fresh.isAccepted());
        assertNotEquals(original.getStorageKey(), fresh.getStorageKey());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getRejectedDecision().getOutcome());
    }

    /**
     * A change notified for domain blue reloads only blue's configuration. Domain red keeps its cached
     * configuration and old limit, although its property changed too, because no change was notified for red.
     */
    @Test
    void changeNotifiedForOneDomainDoesNotReloadAnotherDomain() {
        overrides.setProperty("blue." + RECEIVING_RULE + ".limit", "10");
        overrides.setProperty("red." + RECEIVING_RULE + ".limit", "10");
        DomainRateLimiterConfiguration blue = provider.getConfiguration(BLUE);
        DomainRateLimiterConfiguration red = provider.getConfiguration(RED);

        overrides.setProperty("blue." + RECEIVING_RULE + ".limit", "20");
        overrides.setProperty("red." + RECEIVING_RULE + ".limit", "30");
        notifier.signalPropertyValueChanged("blue", RECEIVING_RULE + ".limit", "20", false);

        assertNotSame(blue, provider.getConfiguration(BLUE));
        assertEquals(20L, receivingConfiguration(BLUE).getLimit());
        assertSame(red, provider.getConfiguration(RED));
        assertEquals(10L, receivingConfiguration(RED).getLimit());
    }

    /**
     * Switching the limiter off and on for a domain takes effect once the change is notified:
     * while it is off, messages are accepted without evaluating any rule; while it is on, receivingGlobal is evaluated.
     */
    @Test
    void enablementChangeSwitchesRuleEvaluationOnAndOff() {
        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "false");
        RateLimiterEvaluationResult disabled = service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1);
        assertTrue(disabled.isAccepted());
        assertTrue(disabled.getDecisions().isEmpty());

        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "true");
        notifier.signalPropertyValueChanged("blue", DOMIBUS_RATE_LIMITER_ENABLED, "true", false);
        assertEquals(List.of("receivingGlobal"), service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().stream().map(RateLimitDecision::getRuleId).toList());

        overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ENABLED, "false");
        notifier.signalPropertyValueChanged("blue", DOMIBUS_RATE_LIMITER_ENABLED, "false", false);
        assertTrue(service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).getDecisions().isEmpty());
    }

    private RateLimitConfiguration receivingConfiguration(Domain domain) {
        return provider.getConfiguration(domain).getRules().stream()
                .filter(rule -> "receivingGlobal".equals(rule.getRuleName()))
                .findFirst().orElseThrow().getConfiguration();
    }
}
