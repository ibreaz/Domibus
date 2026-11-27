package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.DomainSecurityProfileProvider;
import eu.domibus.core.crypto.MultiDomainCryptoServiceImpl;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.property.PropertyChangeNotifierImpl;
import eu.domibus.core.property.listeners.DispatchClientChangeListener;
import eu.domibus.core.property.listeners.SecurityProfileAliasConfigurationsChangeListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RetryJobContextTest {

    private final Domain domain = new Domain("default", "default");
    private final DomibusPropertyProvider properties = mock(DomibusPropertyProvider.class);
    private final MultiDomainCryptoServiceImpl cryptoService = mock(MultiDomainCryptoServiceImpl.class);
    private final DomainSecurityProfileProvider securityProfiles = mock(DomainSecurityProfileProvider.class);
    private AnnotationConfigApplicationContext applicationContext;
    private RetryJobContext retryContext;
    private PropertyChangeNotifierImpl notifier;

    @BeforeEach
    void setUp() {
        DomainService domainService = mock(DomainService.class);
        SecurityProfileProviderImpl profileProvider = mock(SecurityProfileProviderImpl.class);
        when(domainService.getDomain(domain.getCode())).thenReturn(domain);
        when(profileProvider.getDomainSecurityProfileProvider(domain)).thenReturn(securityProfiles);
        when(properties.getBooleanProperty(any(Domain.class), eq(DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED))).thenReturn(true);

        applicationContext = new AnnotationConfigApplicationContext();
        applicationContext.registerBean(DomainContextProvider.class, () -> mock(DomainContextProvider.class));
        applicationContext.registerBean(DomibusPropertyProvider.class, () -> properties);
        applicationContext.registerBean(DomainService.class, () -> domainService);
        applicationContext.getBeanFactory().registerSingleton("cryptoService", cryptoService);
        applicationContext.getBeanFactory().registerSingleton("profileProvider", profileProvider);
        applicationContext.registerBean(DomibusLocalCacheService.class, () -> mock(DomibusLocalCacheService.class));
        applicationContext.registerBean(SignalService.class, () -> mock(SignalService.class));
        // Register the retry listener first: Spring ordering must put both profile refreshers ahead of it.
        applicationContext.register(RetryJobContext.class, SecurityProfileAliasConfigurationsChangeListener.class,
                DispatchClientChangeListener.class, PropertyChangeNotifierImpl.class);
        applicationContext.refresh();
        retryContext = applicationContext.getBean(RetryJobContext.class);
        notifier = applicationContext.getBean(PropertyChangeNotifierImpl.class);
    }

    @AfterEach
    void tearDown() {
        applicationContext.close();
    }

    @ParameterizedTest
    @CsvSource({"domibus.security.profile.rsa.order, 2", "domibus.security.profile.rsa.enabled, false", "domibus.security.profiles.active, false"})
    void securityProfileChangesRefreshBeforeInvalidatingOnlyTheirDomain(String propertyName, String propertyValue) {
        RetryJobContext.RetryLegCache cache = retryContext.createCache(domain.getCode());
        RetryJobContext.RetryLegCache otherCache = retryContext.createCache("other");
        RetryJobContext.MessageRoutingKey key = routingKey();
        LegConfiguration oldLeg = new LegConfiguration();
        LegConfiguration newLeg = new LegConfiguration();
        AtomicReference<LegConfiguration> resolvedLeg = new AtomicReference<>(oldLeg);
        cache.computeIfAbsent(key, () -> RetryJobContext.ResolvedLeg.cacheable(oldLeg));
        otherCache.computeIfAbsent(key, () -> RetryJobContext.ResolvedLeg.cacheable(oldLeg));
        Map<?, ?> originalMap = cache.cache;
        Map<?, ?> otherMap = otherCache.cache;

        doAnswer(invocation -> {
            assertSame(originalMap, cache.cache, "Do not allow stale legs to enter a new cache during profile refresh");
            assertSame(oldLeg, cache.computeIfAbsent(key, () -> RetryJobContext.ResolvedLeg.cacheable(resolvedLeg.get())));
            resolvedLeg.set(newLeg);
            return null;
        }).when(cryptoService).resetSecurityProfiles(domain);
        doAnswer(invocation -> {
            assertSame(originalMap, cache.cache, "The dispatcher also refreshes security profiles before invalidation");
            return null;
        }).when(securityProfiles).init();

        notifier.signalPropertyValueChanged(domain.getCode(), propertyName, propertyValue, false);

        assertNotSame(originalMap, cache.cache);
        assertSame(newLeg, cache.computeIfAbsent(key, () -> RetryJobContext.ResolvedLeg.cacheable(resolvedLeg.get())));
        assertSame(otherMap, otherCache.cache);
        assertSame(oldLeg, otherCache.computeIfAbsent(key, () -> RetryJobContext.ResolvedLeg.cacheable(newLeg)));
        verify(cryptoService).resetSecurityProfiles(domain);
        verify(securityProfiles).init();
    }

    @Test
    void unrelatedPropertyDoesNotInvalidateCache() {
        RetryJobContext.RetryLegCache cache = retryContext.createCache(domain.getCode());
        Map<?, ?> originalMap = cache.cache;

        notifier.signalPropertyValueChanged(domain.getCode(), "domibus.msh.retry.threads", "4", false);

        assertSame(originalMap, cache.cache);
        verifyNoInteractions(cryptoService, securityProfiles);
    }

    @Test
    void disablingCacheKeepsCurrentExecutionUncachedUntilNextExecution() {
        RetryJobContext.RetryLegCache cache = retryContext.createCache(domain.getCode());
        when(properties.getBooleanProperty(domain, DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED)).thenReturn(false);
        notifier.signalPropertyValueChanged(domain.getCode(), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED, "false", false);
        assertNull(cache.cache);

        when(properties.getBooleanProperty(domain, DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED)).thenReturn(true);
        notifier.signalPropertyValueChanged(domain.getCode(), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED, "true", false);
        assertNull(cache.cache);
        assertNotNull(retryContext.createCache(domain.getCode()).cache);
    }

    private RetryJobContext.MessageRoutingKey routingKey() {
        UserMessage message = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        when(message.getPartyInfo().getFrom().getFromPartyId().getValue()).thenReturn("sender");
        when(message.getPartyInfo().getFrom().getRoleValue()).thenReturn("senderRole");
        when(message.getPartyInfo().getTo().getToPartyId().getValue()).thenReturn("receiver");
        when(message.getPartyInfo().getTo().getRoleValue()).thenReturn("receiverRole");
        when(message.getService().getValue()).thenReturn("service");
        when(message.getActionValue()).thenReturn("action");
        return RetryJobContext.MessageRoutingKey.from(message);
    }
}
