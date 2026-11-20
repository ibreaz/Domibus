package eu.domibus.core.spring;

import eu.domibus.api.cluster.ClusterNodeIdentifierService;
import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.encryption.EncryptionService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.pmode.PModeInitializer;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.core.earchive.storage.EArchiveFileStorageProvider;
import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.message.dictionary.StaticDictionaryService;
import eu.domibus.core.metrics.JmsQueueCountSetScheduler;
import eu.domibus.core.multitenancy.lock.SynchronizationService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.plugin.initializer.PluginInitializerProvider;
import eu.domibus.core.plugin.routing.BackendFilterInitializerService;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.core.property.DomibusPropertyValidatorService;
import eu.domibus.core.property.GatewayConfigurationValidator;
import eu.domibus.core.pmode.provider.dynamicdiscovery.TruststoreReferenceReporter;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import eu.domibus.core.user.multitenancy.SuperUserManagementServiceImpl;
import eu.domibus.core.user.ui.UserManagementServiceImpl;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.InOrder;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;

import jakarta.xml.ws.Endpoint;

import static org.mockito.Mockito.*;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusApplicationContextListenerTest {

    @InjectMocks
    DomibusApplicationContextListener domibusApplicationContextListener;

    @Mock
    protected BackendFilterInitializerService backendFilterInitializerService;

    @Mock
    protected EncryptionService encryptionService;

    @Mock
    PModeInitializer pModeInitializer;

    @Mock
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    protected MessageListenerContainerInitializer messageListenerContainerInitializer;

    @Mock
    protected JmsQueueCountSetScheduler jmsQueueCountSetScheduler;

    @Mock
    PayloadPersistence payloadPersistence;

    @Mock
    protected RoutingService routingService;

    @Mock
    protected DomibusQuartzStarter domibusQuartzStarter;

    @Mock
    protected EArchiveFileStorageProvider eArchiveFileStorageProvider;

    @Mock
    protected PluginInitializerProvider pluginInitializerProvider;

    @Mock
    protected StaticDictionaryService staticDictionaryService;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    GatewayConfigurationValidator gatewayConfigurationValidator;

    @Mock
    TruststoreReferenceReporter truststoreReferenceReporter;

    @Mock
    MultiDomainCryptoService multiDomainCryptoService;

    @Mock
    TLSMshCertificateManager tlsMshCertificateManager;

    @Mock
    UserManagementServiceImpl userManagementService;

    @Mock
    DomibusPropertyValidatorService domibusPropertyValidatorService;

    @Mock
    BackendConnectorService backendConnectorService;

    @Mock
    SuperUserManagementServiceImpl superUserManagementService;

    @Mock
    Endpoint mshEndpoint;

    @Mock
    ClusterNodeIdentifierService clusterNodeIdentifierService;

    @Spy
    SynchronizationService synchronizationService = new SynchronizationService(null, null);

    @Test
    public void onApplicationEventThatShouldBeDiscarded(@Mock ContextRefreshedEvent event,
            @Mock ApplicationContext applicationContext) {

        when(event.getApplicationContext()).thenReturn(applicationContext);

        when(applicationContext.getParent()).thenReturn(null);

        domibusApplicationContextListener.onApplicationEvent(event);
        verify(encryptionService, never()).initEncryption();

        verify(backendFilterInitializerService, never()).updateMessageFilters();
    }

    @Test
    void reportTruststoreReferencesBeforeStartingConsumers() {
        domibusApplicationContextListener.executeNonSynchronized(true);

        InOrder order = inOrder(truststoreReferenceReporter, messageListenerContainerInitializer, domibusQuartzStarter);
        order.verify(truststoreReferenceReporter).reportAtStartup();
        order.verify(messageListenerContainerInitializer).initialize();
        order.verify(domibusQuartzStarter).initialize();
    }

    @Test
    void lightweightTestInitializationDoesNotRunStartupReport() {
        domibusApplicationContextListener.executeNonSynchronized(false);

        verifyNoInteractions(truststoreReferenceReporter);
    }

}
