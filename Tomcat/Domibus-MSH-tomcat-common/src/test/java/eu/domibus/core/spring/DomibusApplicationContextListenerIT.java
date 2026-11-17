package eu.domibus.core.spring;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.ClusterNodeIdentifierService;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageStatusEntity;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.api.pmode.PModeInitializer;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.clustering.ClusterNodeIdentifierDao;
import eu.domibus.core.clustering.ClusterNodeIdentifierEntity;
import eu.domibus.core.earchive.storage.EArchiveFileStorageProvider;
import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.dictionary.StaticDictionaryService;
import eu.domibus.core.metrics.JmsQueueCountSetScheduler;
import eu.domibus.core.plugin.initializer.PluginInitializerProvider;
import eu.domibus.core.plugin.validation.DomibusApiSpiVersionValidator;
import eu.domibus.core.pmode.provider.dynamicdiscovery.TruststoreReferenceReporter;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import eu.domibus.jms.spi.InternalJMSException;
import eu.domibus.mock.TransactionalTestService;
import eu.domibus.plugin.initialize.PluginInitializer;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DEPLOYMENT_CLUSTERED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE;

/**
 * Integration tests verifying partial initialization isolation and fatal validation preservation
 * in {@link DomibusApplicationContextListener}.
 */
public class DomibusApplicationContextListenerIT extends AbstractTomcatTestIT {

    private static final String TEST_NODE_ID = "edelivery-15598-node";
    private static final String TEST_SERVER_NAME = "localhost" + TEST_NODE_ID;

    @Autowired
    private PlatformTransactionManager platformTransactionManager;

    @Autowired
    private TransactionalTestService transactionalTestService;

    @Autowired
    private ClusterNodeIdentifierDao clusterNodeIdentifierDao;

    @Autowired
    private ClusterNodeIdentifierService clusterNodeIdentifierService;

    @Autowired
    private StaticDictionaryService staticDictionaryService;

    @Autowired
    private MessageStatusDao messageStatusDao;

    @Autowired
    private JmsQueueCountSetScheduler jmsQueueCountSetScheduler;

    @Autowired
    private DomibusQuartzStarter domibusQuartzStarter;

    private TransactionTemplate transactionTemplate;
    private DomibusApplicationContextListener listenerTarget;

    private boolean originalsCaptured;
    private ClusterNodeIdentifierService originalClusterNodeIdentifierService;
    private PModeInitializer originalPModeInitializer;
    private PluginInitializerProvider originalPluginInitializerProvider;
    private EArchiveFileStorageProvider originalEArchiveFileStorageProvider;
    private TruststoreReferenceReporter originalTruststoreReferenceReporter;
    private MessageListenerContainerInitializer originalMessageListenerContainerInitializer;
    private DomibusApiSpiVersionValidator originalDomibusApiSpiVersionValidator;
    private String originalNodeIdProperty;
    private int originalNodeId;
    private String originalClusteredProperty;
    private String originalEnforcePasswordPolicyProperty;

    private MessageListenerContainerInitializer messageListenerContainerInitializerProbe;

    @BeforeEach
    public void setUp() {
        transactionTemplate = new TransactionTemplate(platformTransactionManager);
        listenerTarget = AopTestUtils.getUltimateTargetObject(domibusApplicationContextListener);

        if (!originalsCaptured) {
            originalClusterNodeIdentifierService = (ClusterNodeIdentifierService) ReflectionTestUtils.getField(listenerTarget, "clusterNodeIdentifierService");
            originalPModeInitializer = (PModeInitializer) ReflectionTestUtils.getField(listenerTarget, "pModeInitializer");
            originalPluginInitializerProvider = (PluginInitializerProvider) ReflectionTestUtils.getField(listenerTarget, "pluginInitializerProvider");
            originalEArchiveFileStorageProvider = (EArchiveFileStorageProvider) ReflectionTestUtils.getField(listenerTarget, "eArchiveFileStorageProvider");
            originalTruststoreReferenceReporter = (TruststoreReferenceReporter) ReflectionTestUtils.getField(listenerTarget, "truststoreReferenceReporter");
            originalMessageListenerContainerInitializer = (MessageListenerContainerInitializer) ReflectionTestUtils.getField(listenerTarget, "messageListenerContainerInitializer");
            originalDomibusApiSpiVersionValidator = (DomibusApiSpiVersionValidator) ReflectionTestUtils.getField(listenerTarget, "domibusApiSpiVersionValidator");
            originalsCaptured = true;
        }

        originalNodeIdProperty = System.getProperty(DOMIBUS_NODE_ID);
        originalNodeId = clusterNodeIdentifierService.getNodeId();
        originalClusteredProperty = domibusPropertyProvider.getProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        originalEnforcePasswordPolicyProperty = domibusPropertyProvider.getProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE);

        messageListenerContainerInitializerProbe = Mockito.mock(MessageListenerContainerInitializer.class);
        ReflectionTestUtils.setField(listenerTarget, "messageListenerContainerInitializer", messageListenerContainerInitializerProbe);
        Mockito.clearInvocations(domibusQuartzStarter);

        deleteTestClusterNodeRecord();
    }

    @AfterEach
    public void tearDown() {
        Object nodeIdentifierTarget = AopTestUtils.getUltimateTargetObject(clusterNodeIdentifierService);
        ReflectionTestUtils.setField(nodeIdentifierTarget, "nodeId", originalNodeId);
        Assertions.assertEquals(originalNodeId, clusterNodeIdentifierService.getNodeId());
        ReflectionTestUtils.setField(listenerTarget, "clusterNodeIdentifierService", originalClusterNodeIdentifierService);
        ReflectionTestUtils.setField(listenerTarget, "pModeInitializer", originalPModeInitializer);
        ReflectionTestUtils.setField(listenerTarget, "pluginInitializerProvider", originalPluginInitializerProvider);
        ReflectionTestUtils.setField(listenerTarget, "eArchiveFileStorageProvider", originalEArchiveFileStorageProvider);
        ReflectionTestUtils.setField(listenerTarget, "truststoreReferenceReporter", originalTruststoreReferenceReporter);
        ReflectionTestUtils.setField(listenerTarget, "messageListenerContainerInitializer", originalMessageListenerContainerInitializer);
        ReflectionTestUtils.setField(listenerTarget, "domibusApiSpiVersionValidator", originalDomibusApiSpiVersionValidator);

        jmsQueueCountSetScheduler.shutdown();

        if (originalNodeIdProperty != null) {
            System.setProperty(DOMIBUS_NODE_ID, originalNodeIdProperty);
        } else {
            System.clearProperty(DOMIBUS_NODE_ID);
        }
        propertyChangeManager.setInternalOrExternalProperty(null, DOMIBUS_DEPLOYMENT_CLUSTERED,
                originalClusteredProperty != null ? originalClusteredProperty : "false", true);
        propertyChangeManager.setInternalOrExternalProperty(null, DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE,
                originalEnforcePasswordPolicyProperty != null ? originalEnforcePasswordPolicyProperty : "false", true);

        deleteTestClusterNodeRecord();
        staticDictionaryService.createStaticDictionaryEntries();
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    }

    @Test
    public void synchronizedStepFailureDoesNotRollBackEarlierStepsOrSkipRemainingStepsInClusterMode() {
        System.setProperty(DOMIBUS_NODE_ID, TEST_NODE_ID);
        propertyChangeManager.setInternalOrExternalProperty(null, DOMIBUS_DEPLOYMENT_CLUSTERED, "true", true);
        deleteSingleDictionaryStatusOnDefaultDomain(MessageStatus.WAITING_FOR_RECEIPT);

        Assertions.assertNull(findClusterNodeByName(TEST_SERVER_NAME));
        Assertions.assertEquals(MessageStatus.values().length - 1, countMessageStatusesOnDefaultDomain());

        AtomicBoolean pluginSyncInitialized = new AtomicBoolean(false);
        AtomicBoolean pluginNonSyncInitialized = new AtomicBoolean(false);
        PluginInitializer failingPluginInitializer = new PluginInitializer() {
            @Override
            public String getName() {
                return "failing-plugin-initializer";
            }

            @Override
            public void initializeNonSynchronized() {
                throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Simulated non-synchronized plugin initializer failure");
            }

            @Override
            public void initializeWithLockIfNeeded() {
                transactionalTestService.doInTransactionalMethod(() -> {
                    throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Simulated synchronized plugin initializer failure");
                });
            }
        };
        registerPluginInitializers(List.of(failingPluginInitializer, createHealthyPluginInitializer(pluginSyncInitialized, pluginNonSyncInitialized)));

        PModeInitializer failingPModeInitializer = () -> transactionalTestService.doInTransactionalMethod(() -> {
            throw new InternalJMSException("JMXConnector failed to connect. Please check the values of the properties domibus.jmx.user and domibus.jmx.password.");
        });
        ReflectionTestUtils.setField(listenerTarget, "pModeInitializer", failingPModeInitializer);

        Assertions.assertDoesNotThrow(() -> domibusApplicationContextListener.initialize());

        Assertions.assertNotNull(findClusterNodeByName(TEST_SERVER_NAME),
                "Cluster node identifier persisted by an earlier synchronized step must not be rolled back when a later step fails");
        Assertions.assertEquals(MessageStatus.values().length, countMessageStatusesOnDefaultDomain(),
                "Static dictionary entries must remain populated when a later synchronized step fails");
        Assertions.assertTrue(pluginSyncInitialized.get(),
                "Subsequent synchronized steps must still execute after an earlier step fails");
        Assertions.assertTrue(pluginNonSyncInitialized.get(),
                "Non-synchronized plugin initialization must still execute");
        Mockito.verify(messageListenerContainerInitializerProbe).initialize();
        Mockito.verify(domibusQuartzStarter).initialize();
    }

    @Test
    public void earlySynchronizedStepFailureStillPopulatesStaticDictionariesAndRunsRemainingSteps() {
        propertyChangeManager.setInternalOrExternalProperty(null, DOMIBUS_DEPLOYMENT_CLUSTERED, "true", true);
        deleteSingleDictionaryStatusOnDefaultDomain(MessageStatus.WAITING_FOR_RECEIPT);
        Assertions.assertEquals(MessageStatus.values().length - 1, countMessageStatusesOnDefaultDomain());

        ClusterNodeIdentifierService failingNodeIdService = new ClusterNodeIdentifierService() {
            @Override
            public void fetchOrCreateNodeId() {
                transactionalTestService.doInTransactionalMethod(() -> {
                    throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Simulated node id initialization failure");
                });
            }

            @Override
            public int getNodeId() {
                return clusterNodeIdentifierService.getNodeId();
            }

            @Override
            public int getNodeIdBits() {
                return clusterNodeIdentifierService.getNodeIdBits();
            }
        };
        ReflectionTestUtils.setField(listenerTarget, "clusterNodeIdentifierService", failingNodeIdService);

        AtomicBoolean pModeInitialized = new AtomicBoolean(false);
        ReflectionTestUtils.setField(listenerTarget, "pModeInitializer", (PModeInitializer) () -> pModeInitialized.set(true));

        AtomicBoolean pluginSyncInitialized = new AtomicBoolean(false);
        AtomicBoolean pluginNonSyncInitialized = new AtomicBoolean(false);
        registerSinglePluginInitializer(pluginSyncInitialized, pluginNonSyncInitialized);

        Assertions.assertDoesNotThrow(() -> domibusApplicationContextListener.initialize());

        Assertions.assertEquals(MessageStatus.values().length, countMessageStatusesOnDefaultDomain(),
                "Static dictionary entries must be created even when an earlier synchronized step fails");
        Assertions.assertTrue(pModeInitialized.get(),
                "PMode initialization step must still execute after an earlier synchronized step fails");
        Assertions.assertTrue(pluginSyncInitialized.get(),
                "Plugin synchronized initialization step must still execute after an earlier synchronized step fails");
    }

    @Test
    public void nonSynchronizedStepFailureDoesNotAbortRemainingNonSynchronizedSteps() {
        EArchiveFileStorageProvider failingEArchiveProvider = Mockito.mock(EArchiveFileStorageProvider.class);
        Mockito.doThrow(new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Simulated eArchive storage initialization failure"))
                .when(failingEArchiveProvider).initialize();
        ReflectionTestUtils.setField(listenerTarget, "eArchiveFileStorageProvider", failingEArchiveProvider);

        TruststoreReferenceReporter truststoreReporterProbe = Mockito.mock(TruststoreReferenceReporter.class);
        ReflectionTestUtils.setField(listenerTarget, "truststoreReferenceReporter", truststoreReporterProbe);

        AtomicBoolean pluginSyncInitialized = new AtomicBoolean(false);
        AtomicBoolean pluginNonSyncInitialized = new AtomicBoolean(false);
        registerSinglePluginInitializer(pluginSyncInitialized, pluginNonSyncInitialized);

        Assertions.assertDoesNotThrow(() -> domibusApplicationContextListener.initialize());

        Assertions.assertTrue(pluginNonSyncInitialized.get(),
                "Subsequent non-synchronized plugin initialization must still execute after an earlier non-synchronized step fails");
        Mockito.verify(truststoreReporterProbe).reportAtStartup();
        Mockito.verify(messageListenerContainerInitializerProbe).initialize();
        Mockito.verify(domibusQuartzStarter).initialize();
    }

    @Test
    public void fatalStartupValidationsStillPropagateExceptions() {
        DomibusApiSpiVersionValidator failingVersionValidator = Mockito.mock(DomibusApiSpiVersionValidator.class);
        Mockito.doThrow(new DomibusApiSpiVersionException("Incompatible plugin API version"))
                .when(failingVersionValidator).validateApiAndSpiVersions();
        ReflectionTestUtils.setField(listenerTarget, "domibusApiSpiVersionValidator", failingVersionValidator);

        DomibusApiSpiVersionException versionException = Assertions.assertThrows(DomibusApiSpiVersionException.class,
                () -> domibusApplicationContextListener.initialize());
        Assertions.assertTrue(StringUtils.contains(versionException.getMessage(), "Incompatible plugin API version"));

        ReflectionTestUtils.setField(listenerTarget, "domibusApiSpiVersionValidator", originalDomibusApiSpiVersionValidator);
        propertyChangeManager.setInternalOrExternalProperty(null, DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE, "true", true);

        DomibusPropertyException passwordException = Assertions.assertThrows(DomibusPropertyException.class,
                () -> domibusApplicationContextListener.initialize());
        Assertions.assertTrue(StringUtils.contains(passwordException.getMessage(), "all password properties must match"));
    }

    private void registerSinglePluginInitializer(AtomicBoolean syncCalled, AtomicBoolean nonSyncCalled) {
        registerPluginInitializers(Collections.singletonList(createHealthyPluginInitializer(syncCalled, nonSyncCalled)));
    }

    private PluginInitializer createHealthyPluginInitializer(AtomicBoolean syncCalled, AtomicBoolean nonSyncCalled) {
        return new PluginInitializer() {
            @Override
            public String getName() {
                return "test-plugin-initializer";
            }

            @Override
            public void initializeNonSynchronized() {
                nonSyncCalled.set(true);
            }

            @Override
            public void initializeWithLockIfNeeded() {
                syncCalled.set(true);
            }
        };
    }

    private void registerPluginInitializers(List<PluginInitializer> initializers) {
        PluginInitializerProvider providerProbe = new PluginInitializerProvider(backendConnectorProvider) {
            @Override
            public List<PluginInitializer> getPluginInitializersForEnabledPlugins() {
                return initializers;
            }
        };
        ReflectionTestUtils.setField(listenerTarget, "pluginInitializerProvider", providerProbe);
    }

    private void deleteSingleDictionaryStatusOnDefaultDomain(MessageStatus status) {
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        transactionTemplate.executeWithoutResult(tx -> {
            MessageStatusEntity entity = messageStatusDao.findByValue(status);
            if (entity != null) {
                messageStatusDao.delete(entity);
            }
        });
    }

    private int countMessageStatusesOnDefaultDomain() {
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        Integer count = transactionTemplate.execute(tx -> messageStatusDao.findAll().size());
        return count != null ? count : 0;
    }

    private ClusterNodeIdentifierEntity findClusterNodeByName(String serverName) {
        domainContextProvider.clearCurrentDomain();
        try {
            return transactionTemplate.execute(tx -> clusterNodeIdentifierDao.findByNodeName(serverName));
        } finally {
            domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        }
    }

    private void deleteTestClusterNodeRecord() {
        domainContextProvider.clearCurrentDomain();
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                ClusterNodeIdentifierEntity entity = clusterNodeIdentifierDao.findByNodeName(TEST_SERVER_NAME);
                if (entity != null) {
                    em.remove(em.contains(entity) ? entity : em.merge(entity));
                }
            });
        } finally {
            domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        }
    }
}
