package eu.domibus.core.spring;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.ClusterNodeIdentifierService;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageStatusEntity;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.core.clustering.ClusterNodeIdentifierDao;
import eu.domibus.core.clustering.ClusterNodeIdentifierEntity;
import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.jpa.DomibusConnectionProvider;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.dictionary.StaticDictionaryService;
import eu.domibus.core.plugin.initializer.PluginInitializerProvider;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.ConfigurationRawDAO;
import eu.domibus.core.pmode.PModeInitializerImpl;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import eu.domibus.jms.spi.InternalJMSException;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.plugin.initialize.PluginInitializer;
import jakarta.jms.Topic;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Uses the existing H2 fixture with single-tenant application wiring from context creation.
 * All application connections use the fixture's default business schema (test_domain2);
 * the additional fixture schemas are not used by this startup flow.
 */
@TestPropertySource(properties = {
        "domibus.database.general.schema=",
        "domibus.database.schema=test_domain2",
        "domibus.deployment.clustered=true",
        "domibus.metrics.monitor.jms.queues=false",
        "domibus.passwordPolicy.defaultUser.create=false"
})
public class DomibusSingleTenantInitializationIT extends AbstractTomcatTestIT {

    @Autowired
    private PlatformTransactionManager platformTransactionManager;
    @Autowired
    private DomibusConfigurationService configurationService;
    @Autowired
    private DomibusConnectionProvider singleTenantConnectionProvider;
    @Autowired
    private PModeInitializerImpl pModeInitializer;
    @Autowired
    private JMSManager jmsManager;
    @Autowired
    private MessageStatusDao messageStatusDao;
    @Autowired
    private StaticDictionaryService staticDictionaryService;
    @Autowired
    private ConfigurationDAO configurationDAO;
    @Autowired
    private ConfigurationRawDAO configurationRawDAO;
    @Autowired
    private ClusterNodeIdentifierService clusterNodeIdentifierService;
    @Autowired
    private ClusterNodeIdentifierDao clusterNodeIdentifierDao;
    @Autowired
    private ServerInfoService serverInfoService;
    @Autowired
    private DomibusQuartzStarter domibusQuartzStarter;

    private TransactionTemplate transactions;
    private Object listenerTarget;
    private Object jmsManagerTarget;
    private Object originalPluginInitializerProvider;
    private Object originalMessageListenerContainerInitializer;
    private InternalJMSManager originalTransport;
    private int originalNodeId;
    private String serverName;
    private boolean nodeAlreadyRegistered;
    private MessageListenerContainerInitializer consumersProbe;
    private final AtomicInteger synchronizedPlugins = new AtomicInteger();
    private final AtomicInteger nonSynchronizedPlugins = new AtomicInteger();

    /** The multi-tenant base bootstrap creates a super user and visits tenant schemas; neither applies here. */
    @Override
    @BeforeEach
    public void initInstance() {
        setAuth();
        Mockito.when(backendConnectorProvider.getBackendConnectors()).thenReturn(getBackendConnectors());
    }

    @BeforeEach
    public void setUp() {
        transactions = new TransactionTemplate(platformTransactionManager);
        listenerTarget = AopTestUtils.getUltimateTargetObject(domibusApplicationContextListener);
        jmsManagerTarget = AopTestUtils.getUltimateTargetObject(jmsManager);
        originalTransport = (InternalJMSManager) ReflectionTestUtils.getField(jmsManagerTarget, "internalJmsManager");
        originalPluginInitializerProvider = ReflectionTestUtils.getField(listenerTarget, "pluginInitializerProvider");
        originalMessageListenerContainerInitializer = ReflectionTestUtils.getField(listenerTarget, "messageListenerContainerInitializer");
        originalNodeId = clusterNodeIdentifierService.getNodeId();
        serverName = serverInfoService.getServerName();
        nodeAlreadyRegistered = transactions.execute(tx -> clusterNodeIdentifierDao.findByNodeName(serverName) != null);

        consumersProbe = Mockito.mock(MessageListenerContainerInitializer.class);
        ReflectionTestUtils.setField(listenerTarget, "messageListenerContainerInitializer", consumersProbe);
        PluginInitializer healthyPlugin = new PluginInitializer() {
            @Override
            public String getName() {
                return "single-tenant-startup-probe";
            }

            @Override
            public void initializeWithLockIfNeeded() {
                synchronizedPlugins.incrementAndGet();
            }

            @Override
            public void initializeNonSynchronized() {
                nonSynchronizedPlugins.incrementAndGet();
            }
        };
        PluginInitializerProvider plugins = new PluginInitializerProvider(backendConnectorProvider) {
            @Override
            public List<PluginInitializer> getPluginInitializersForEnabledPlugins() {
                return List.of(healthyPlugin);
            }
        };
        ReflectionTestUtils.setField(listenerTarget, "pluginInitializerProvider", plugins);
        Mockito.clearInvocations(domibusQuartzStarter);
    }

    @AfterEach
    public void tearDown() {
        ReflectionTestUtils.setField(jmsManagerTarget, "internalJmsManager", originalTransport);
        ReflectionTestUtils.setField(listenerTarget, "pluginInitializerProvider", originalPluginInitializerProvider);
        ReflectionTestUtils.setField(listenerTarget, "messageListenerContainerInitializer", originalMessageListenerContainerInitializer);
        Object nodeIdentifierTarget = AopTestUtils.getUltimateTargetObject(clusterNodeIdentifierService);
        ReflectionTestUtils.setField(nodeIdentifierTarget, "nodeId", originalNodeId);
        assertEquals(originalNodeId, clusterNodeIdentifierService.getNodeId());
        if (!nodeAlreadyRegistered) {
            transactions.executeWithoutResult(tx -> {
                ClusterNodeIdentifierEntity node = clusterNodeIdentifierDao.findByNodeName(serverName);
                if (node != null) {
                    em.remove(node);
                }
            });
        }
        pModeTestService.deleteCurrentPMode();
        pModeProvider.invalidateConfiguration();
        staticDictionaryService.createStaticDictionaryEntries();
        domainContextProvider.clearCurrentDomain();
    }

    @Test
    public void realDefaultPModeSignalFailurePreservesDictionariesAndAllowsStartupAndRetry() throws Exception {
        assertTrue(configurationService.isSingleTenantAware());
        assertTrue(domibusPropertyProvider.isSingleTenantAware());
        assertTrue(configurationService.isClusterDeployment());
        assertSame(pModeInitializer, ReflectionTestUtils.getField(listenerTarget, "pModeInitializer"));
        try (var connection = singleTenantConnectionProvider.getConnection()) {
            assertEquals("test_domain2", connection.getSchema());
        }
        assertFalse(pModeProvider.isConfigurationLoaded());
        assertFalse(configurationExists());

        staticDictionaryService.createStaticDictionaryEntries();
        transactions.executeWithoutResult(tx -> {
            MessageStatusEntity status = messageStatusDao.findByValue(MessageStatus.WAITING_FOR_RECEIPT);
            assertNotNull(status);
            messageStatusDao.delete(status);
        });
        assertEquals(MessageStatus.values().length - 1, countStatuses());

        AtomicBoolean rejectPModeSignal = new AtomicBoolean(true);
        AtomicInteger pModeSignals = new AtomicInteger();
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class, AdditionalAnswers.delegatesTo(originalTransport));
        Mockito.doAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            pModeSignals.incrementAndGet();
            if (rejectPModeSignal.get()) {
                throw new InternalJMSException("JMXConnector failed to connect. Please check the values of the properties domibus.jmx.user and domibus.jmx.password.");
            }
            originalTransport.sendMessageToTopic(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
            return null;
        }).when(transport).sendMessageToTopic(
                Mockito.argThat(message -> Command.RELOAD_PMODE.equals(message.getProperties().get(Command.COMMAND))),
                Mockito.any(Topic.class), Mockito.eq(true));
        ReflectionTestUtils.setField(jmsManagerTarget, "internalJmsManager", transport);

        assertDoesNotThrow(() -> domibusApplicationContextListener.initialize());

        assertEquals(1, pModeSignals.get(), "The real default PMode upload must reach the failing JMS signal");
        assertEquals(MessageStatus.values().length, countStatuses(), "The PMode rollback must not roll back the earlier dictionary step");
        assertFalse(configurationExists());
        assertNull(transactions.execute(tx -> configurationRawDAO.getCurrentRawConfiguration()));
        assertFalse(pModeProvider.isConfigurationLoaded());
        assertEquals(1, synchronizedPlugins.get());
        assertEquals(1, nonSynchronizedPlugins.get());
        Mockito.verify(consumersProbe).initialize();
        Mockito.verify(domibusQuartzStarter).initialize();

        rejectPModeSignal.set(false);
        assertDoesNotThrow(() -> domibusApplicationContextListener.initialize());

        assertEquals(2, pModeSignals.get());
        assertTrue(configurationExists());
        assertNotNull(transactions.execute(tx -> configurationRawDAO.getCurrentRawConfiguration()));
        assertTrue(pModeProvider.isConfigurationLoaded());
        assertEquals(MessageStatus.values().length, countStatuses());
        assertEquals(2, synchronizedPlugins.get());
        assertEquals(2, nonSynchronizedPlugins.get());
        Mockito.verify(consumersProbe, Mockito.times(2)).initialize();
        Mockito.verify(domibusQuartzStarter, Mockito.times(2)).initialize();
    }

    private int countStatuses() {
        return transactions.execute(tx -> messageStatusDao.findAll().size());
    }

    private boolean configurationExists() {
        return transactions.execute(tx -> configurationDAO.configurationExists());
    }
}
