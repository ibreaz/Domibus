package eu.domibus.core.property.listeners;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyChangeListener;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.proxy.DomibusProxyService;
import eu.domibus.api.scheduler.DomibusScheduler;
import eu.domibus.core.crypto.TLSMshTruststorePropertyChangeListener;
import eu.domibus.common.model.configuration.Identifier;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.DomainSecurityProfileProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.email.EmailDefaultService;
import eu.domibus.core.alerts.configuration.account.AccountDisabledModuleConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.global.CommonConfigurationManager;
import eu.domibus.core.alerts.configuration.messaging.MessagingConfigurationManager;
import eu.domibus.core.alerts.model.service.ConfigurationLoader;
import eu.domibus.core.certificate.revocation.crl.CRLRevocationCheckStrategy;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.logging.cxf.DomibusLoggingEventSender;
import eu.domibus.core.message.pull.PullFrequencyHelper;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.GatewayConfigurationValidator;
import eu.domibus.core.rest.validators.*;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import org.apache.commons.lang3.Strings;
import org.apache.cxf.ext.logging.LoggingFeature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertiesChangeListenersTest {

    public static final String DEFAULT_PARTY_ID = "domibus-blue";
    BlacklistChangeListener blacklistChangeListener;

    @InjectMocks
    FieldBlacklistValidator fieldBlacklistValidator;

    @InjectMocks
    ItemsBlacklistValidator itemsBlacklistValidator;

    @InjectMocks
    ObjectBlacklistValidator objectBlacklistValidator;

    @InjectMocks
    ObjectPropertiesMapBlacklistValidator objectPropertiesMapBlacklistValidator;

    @InjectMocks
    ConcurrencyChangeListener concurrencyChangeListener;

    @InjectMocks
    CronExpressionChangeListener cronExpressionChangeListener;

    @InjectMocks
    DispatchClientChangeListener dispatchClientChangeListener;

    @InjectMocks
    DomainTitleChangeListener domainTitleChangeListener;

    @InjectMocks
    DynamicDiscoveryEndpointChangeListener dynamicDiscoveryEndpointChangeListener;

    @InjectMocks
    DynamicDiscoveryClientChangeListener dynamicDiscoveryClientChangeListener;

    @InjectMocks
    PayloadEncryptionChangeListener payloadEncryptionChangeListener;

    @InjectMocks
    ProxyChangeListener proxyChangeListener;

    @InjectMocks
    PullConfigurationChangeListener pullConfigurationChangeListener;

    @InjectMocks
    SmartRetryMonitoringListener smartRetryMonitoringListener;

    @InjectMocks
    SmartRetryChangeListener smartRetryChangeListener;

    @InjectMocks
    StorageChangeListener storageChangeListener;

    @InjectMocks
    AlertActiveChangeListener alertActiveChangeListener;

    @InjectMocks
    AlertCommonConfigurationChangeListener alertCommonConfigurationChangeListener;

    @InjectMocks
    AlertMailChangeListener alertMailChangeListener;

    @InjectMocks
    CRLChangeListener crlChangeListener;

    @InjectMocks
    DomibusLoggingApacheCXFChangeListener loggingApacheCXFChangeListener;

    @InjectMocks
    CorePropertyMetadataManagerImpl corePropertyMetadataManager;

    @Mock
    DomainService domainService;

    @Mock
    ApplicationContext applicationContext;

    @Mock
    MessageListenerContainerInitializer messageListenerContainerInitializer;

    @Mock
    DomibusQuartzStarter domibusQuartzStarter;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    protected MultiDomainCryptoService cryptoService;

    @Mock
    protected GatewayConfigurationValidator gatewayConfigurationValidator;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    protected PModeProvider pModeProvider;

    @Mock
    protected PayloadEncryptionService payloadEncryptionService;

    @Mock
    protected DomibusProxyService domibusProxyService;

    @Mock
    private PullFrequencyHelper pullFrequencyHelper;

    @Mock
    DomibusScheduler domibusScheduler;

    @Mock
    private EmailDefaultService emailService;

    @Mock
    private AlertConfigurationService alertConfigurationService;

    @Mock
    private ConfigurationLoader<AccountDisabledModuleConfiguration> pluginAccountDisabledConfigurationLoader;

    @Mock
    MessagingConfigurationManager messagingConfigurationManager;

    @Mock
    CRLRevocationCheckStrategy certificateRevocationCheckStrategy;

    @Mock
    LoggingFeature loggingFeature;

    @Mock
    DomibusLoggingEventSender loggingSender;

    @Mock
    CommonConfigurationManager configurationManager;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    TLSMshCertificateManager tlsMshCertificateManager;

    @Mock
    SmartRetryService smartRetryService;

    @Mock
    DomainSecurityProfileProvider domainSecurityProfileProvider;

    @Mock
    DomibusPayloadManagerSpi domibusPayloadManagerSpi;

    @InjectMocks
    TLSMshTruststorePropertyChangeListener tlsMshTruststorePropertyChangeListener;

    @Test
    public void testPropertyChangeListeners() {
        blacklistChangeListener = new BlacklistChangeListener();

        List<BaseBlacklistValidator<? extends Annotation, ?>> blacklistValidators = Arrays.asList(
                fieldBlacklistValidator,
                itemsBlacklistValidator,
                objectBlacklistValidator,
                objectPropertiesMapBlacklistValidator
        );
        ReflectionTestUtils.setField(blacklistChangeListener, "blacklistValidators", blacklistValidators);
        // Mockito uses constructor injection for this validator, so its @Autowired fields are not populated
        ReflectionTestUtils.setField(objectPropertiesMapBlacklistValidator, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(objectPropertiesMapBlacklistValidator, "listValidator", itemsBlacklistValidator);

        DomibusPropertyChangeListener[] domibusPropertyChangeListeners = new DomibusPropertyChangeListener[]{
                blacklistChangeListener,
                concurrencyChangeListener,
                cronExpressionChangeListener,
                dispatchClientChangeListener,
                domainTitleChangeListener,
                dynamicDiscoveryEndpointChangeListener,
                dynamicDiscoveryClientChangeListener,
                payloadEncryptionChangeListener,
                proxyChangeListener,
                pullConfigurationChangeListener,
                smartRetryMonitoringListener,
                smartRetryChangeListener,
                storageChangeListener,
                crlChangeListener,
                loggingApacheCXFChangeListener,
                alertActiveChangeListener,
                alertCommonConfigurationChangeListener,
                alertMailChangeListener,
                tlsMshTruststorePropertyChangeListener,
        };

        when(pModeProvider.findAllParties()).thenReturn(List.of(getParty()));
        when(domainService.getDomain(anyString())).thenReturn(DomainService.DEFAULT_DOMAIN);
        when(securityProfileProvider.getDomainSecurityProfileProvider(any(Domain.class))).thenReturn(domainSecurityProfileProvider);
        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(any(Domain.class))).thenReturn(domibusPayloadManagerSpi);

        Map<String, DomibusPropertyMetadata> properties = corePropertyMetadataManager.getKnownProperties();

        for (String propertyName : properties.keySet()) {
            if (corePropertyMetadataManager.hasKnownProperty(propertyName)) {
                for (DomibusPropertyChangeListener listener : domibusPropertyChangeListeners) {
                    if (listener.handlesProperty(propertyName)) {
                        String testValue = testPropertyValue(propertyName);
                        listener.propertyValueChanged("default", propertyName, testValue);
                    }
                }
            }
        }
        for (BaseBlacklistValidator<? extends Annotation, ?> blacklistValidator : blacklistValidators) {
            blacklistValidator.reset();
        }
        verify(pullFrequencyHelper, times(5)).reset();
        verify(payloadEncryptionService).createPayloadEncryptionKeyIfNotExists(any(Domain.class));
        verify(domibusProxyService, times(6)).resetProxy();
        verify(messageListenerContainerInitializer, times(7)).setConcurrency(any(Domain.class), anyString(), anyString());
        verify(domibusScheduler, times(20)).rescheduleJob(any(Domain.class), anyString(), anyString());
        verify(domibusScheduler).rescheduleJob(DomainService.DEFAULT_DOMAIN, "jmsRecoveryJob", "0 0/11 * * * ?");
        verify(domibusLocalCacheService, times(64)).clearCache(anyString());
        verify(pModeProvider).refresh();

        verify(emailService, times(7)).reset();
        verify(alertConfigurationService).resetAll();

        verify(emailService, times(7)).reset();
        verify(certificateRevocationCheckStrategy).resetAndClearCache();

        verify(loggingFeature).setLimit(anyInt());
        verify(loggingSender).setPrintMetadata(anyBoolean());
        verify(loggingSender).setPrintPayload(anyBoolean());

        verify(tlsMshCertificateManager, times(10)).resetTLSTruststore();
    }

    private Party getParty() {
        Party party = new Party();
        Identifier identifier = new Identifier();
        identifier.setPartyId(DEFAULT_PARTY_ID);
        party.setIdentifiers(List.of(identifier));
        return party;
    }

    private String testPropertyValue(String propertyName) {
        if(Strings.CI.endsWith(propertyName, "smart.retry.enabled")){
            return DEFAULT_PARTY_ID;
        }
        if (propertyName.endsWith("active") || propertyName.endsWith("enabled")) {
            return "true";
        } else if (propertyName.contains(".cron")) {
            return "0 0/11 * * * ?";
        } else if (propertyName.contains("concurrency") || propertyName.contains("concurency")) {
            return "10-20";
        } else {
            return "123";
        }
    }
}
