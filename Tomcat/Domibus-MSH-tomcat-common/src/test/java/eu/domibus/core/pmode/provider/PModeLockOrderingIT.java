package eu.domibus.core.pmode.provider;

import com.zaxxer.hikari.HikariDataSource;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.party.Party;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.plugin.handler.MessageSubmitterImpl;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryDeletePmodePartiesCommandTask;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.web.rest.PModeResource;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.MessageTestUtility;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.jms.Connection;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;
import jakarta.jms.Topic;

import javax.sql.DataSource;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DEPLOYMENT_CLUSTERED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/** Real PMode upload/Parties Save transactions; H2 evidence does not establish Oracle/MySQL behavior. */
class PModeLockOrderingIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PModeLockOrderingIT.class);

    @Autowired
    private PartyService partyService;

    @Autowired
    private ConfigurationDAO configurationDAO;

    @Autowired
    private DynamicPartyDao dynamicPartyDao;

    @Autowired
    private DynamicPartyNameGenerator dynamicPartyNameGenerator;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PModeService pModeService;

    @Autowired
    @Qualifier("transactionManager")
    private PlatformTransactionManager pmodeTransactionManager;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate clusterJmsSender;

    @Autowired
    private Topic clusterCommandTopic;

    @Autowired
    private DynamicDiscoveryDeletePmodePartiesCommandTask deletePmodePartiesCommand;

    @Autowired
    private PModeResource pModeResource;

    @Autowired
    private MessageSubmitterImpl messageSubmitter;

    @Autowired
    private eu.domibus.core.multitenancy.lock.SynchronizedTransactionService synchronizedTransactions;

    @Autowired
    private eu.domibus.core.certificate.CertificateDao certificateDao;

    @Autowired
    private eu.domibus.web.rest.TestingResource testingResource;
    @Autowired
    private eu.domibus.core.clustering.ControllerListenerService controllerListener;
    @Autowired
    private eu.domibus.core.ebms3.receiver.policy.SetPolicyInServerInterceptor incomingPolicy;
    @Autowired
    private eu.domibus.test.common.SoapSampleUtil soapSampleUtil;

    private byte[] pmode;

    @BeforeEach
    void setUpPMode() throws Exception {
        // Same real upload and resource as UploadPModeIT.testSavePModeOk.
        deleteCurrentPMode();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("samplePModes/domibus-configuration-valid.xml")) {
            assertNotNull(input);
            pmode = IOUtils.toByteArray(input);
        }
        pModeProvider.updatePModes(pmode, "EDELIVERY-17629 baseline");
    }

    @AfterEach
    void cleanPMode() {
        setAuth();
        deleteCurrentPMode();
        pModeProvider.invalidateConfiguration();
    }

    /**
     * Both entry points must serialize before changing the same configuration graph. The probes only pause
     * existing DAO calls; neither worker receives a test-created outer transaction or a test-owned monitor.
     */
    @ParameterizedTest(name = "Parties Save starts first: {0}, service upload: {1}")
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void uploadAndPartiesSaveCompleteWithoutLockInversion(boolean saveFirst, boolean serviceUpload) throws Exception {
        assertWritersComplete(saveFirst, () -> upload(pmode, serviceUpload), null);
    }

    /** Restore selects a persisted older version; Save writes a third endpoint to make serialization visible. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoreAndPartiesSaveCompleteWithoutLockInversion(boolean saveFirst) throws Exception {
        final long archivedId = prepareArchivedPMode();
        final String archivedEndpoint = configurationEndpoint(pmode);
        assertWritersComplete(saveFirst, () -> restoreArchivedPMode(archivedId), archivedEndpoint);
        final String expectedEndpoint = saveFirst ? archivedEndpoint : "http://saved.example/msh";
        assertEquals(expectedEndpoint, pModeProvider.getGatewayParty().getEndpoint());
        assertEquals(expectedEndpoint, configurationDAO.readEager().getParty().getEndpoint());
        assertEquals(expectedEndpoint, configurationEndpoint(pModeService.getPModeFile(pModeProvider.getCurrentPmode().getId())));
        assertNotEquals(archivedId, pModeProvider.getCurrentPmode().getId(), "Restore creates a new archive entry");
        assertArrayEquals(pmode, pModeService.getPModeFile(archivedId), "The selected archived version remains unchanged");
    }

    private void assertWritersComplete(boolean saveFirst, Callable<List<ValidationIssue>> writer, String restoredEndpoint) throws Exception {
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        assertFalse(parties.isEmpty());
        if (restoredEndpoint != null) {
            parties.stream().filter(party -> party.getName().equals(pModeProvider.getGatewayParty().getName()))
                    .forEach(party -> party.setEndpoint("http://saved.example/msh"));
        }
        try (PModeWriteProbe probe = new PModeWriteProbe(saveFirst, writer, restoredEndpoint)) {
            CompletableFuture<List<ValidationIssue>> upload = null;
            CompletableFuture<List<ValidationIssue>> save = null;
            boolean cycleObserved;
            try {
                if (saveFirst) {
                    save = probe.submitSave(parties);
                    assertTrue(probe.saveEntered.await(10, TimeUnit.SECONDS), "Save must enter with the domain monitor held");
                    upload = probe.submitUpload();
                    // Fixed code waits before SQL; old code reaches its flushed writes while Save owns the monitor.
                    await().atMost(5, TimeUnit.SECONDS).until(() -> probe.uploadFlushed.getCount() == 0 || probe.uploadWaitsOnSaveMonitor());
                    probe.resumeUpload.countDown();
                    await().atMost(5, TimeUnit.SECONDS).until(probe::uploadWaitsOnSaveMonitor);
                    probe.resumeSave.countDown();
                } else {
                    upload = probe.submitUpload();
                    assertTrue(probe.uploadFlushed.await(10, TimeUnit.SECONDS), "Upload must flush the real configuration replacement");
                    save = probe.submitSave(parties);
                    await().atMost(5, TimeUnit.SECONDS).until(() -> probe.saveWaitsOnUploadRows() || probe.saveWaitsOnUploadMonitor());
                    probe.resumeUpload.countDown();
                }

                final CompletableFuture<List<ValidationIssue>> runningUpload = upload;
                final CompletableFuture<List<ValidationIssue>> runningSave = save;
                await().atMost(5, TimeUnit.SECONDS).until(() ->
                        probe.hasLockCycle() || (runningUpload.isDone() && runningSave.isDone()));
                cycleObserved = probe.hasLockCycle();
                if (cycleObserved) {
                    probe.logLockCycle(saveFirst);
                }
            } finally {
                probe.resumeSave.countDown();
                probe.resumeUpload.countDown();
                // Await both actual transaction outcomes before removing advice or restoring shared PMode state.
                try {
                    joinAndLogFailure(save, "Parties Save");
                } finally {
                    joinAndLogFailure(upload, "PMode upload");
                }
            }

            final CompletableFuture<List<ValidationIssue>> completedUpload = upload;
            final CompletableFuture<List<ValidationIssue>> completedSave = save;
            assertAll("Both PMode writers must finish without a Java-monitor/SQL-row lock cycle",
                    () -> assertFalse(cycleObserved, "Upload waits for Save's domain monitor while Save waits for Upload's SQL rows"),
                    () -> assertDoesNotThrow(() -> completedUpload.get(1, TimeUnit.SECONDS)),
                    () -> assertDoesNotThrow(() -> completedSave.get(1, TimeUnit.SECONDS)));
            if (restoredEndpoint != null) {
                assertTrue(probe.restorationCommitted.get(), "The selected archive must be restored and committed before the next writer");
            }
            assertEquals(parties.size(), pModeProvider.findAllParties().size());
            assertEquals(parties.size(), configurationDAO.readEager().getBusinessProcesses().getParties().size());
        }
    }

    /**
     * Real writer and cluster command, paused while refresh has cleared the shared configuration. Detect the
     * reverse lock order before resuming refresh: otherwise onAfterPModeUpdate completes a permanent JVM
     * monitor deadlock. Abort the writer transaction on regression so this test can still clean up safely.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void clusterDeletionDoesNotInvertProviderAndDomainMonitors(boolean throughPartiesSave) throws Exception {
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        assertClusterDeletionOrder(() -> throughPartiesSave ? partyService.updateParties(parties, new HashMap<>()) : upload(pmode, false));
    }

    @Test
    void restoreAndClusterDeletionDoNotInvertProviderAndDomainMonitors() throws Exception {
        final long archivedId = prepareArchivedPMode();
        assertClusterDeletionOrder(() -> restoreArchivedPMode(archivedId));
        assertEquals(configurationEndpoint(pmode), pModeProvider.getGatewayParty().getEndpoint());
        assertEquals(configurationEndpoint(pmode), configurationDAO.readEager().getParty().getEndpoint());
        assertArrayEquals(pmode, pModeService.getPModeFile(pModeProvider.getCurrentPmode().getId()));
        assertNotEquals(archivedId, pModeProvider.getCurrentPmode().getId());
    }

    private void assertClusterDeletionOrder(Callable<List<ValidationIssue>> operation) throws Exception {
        final Object provider = AopTestUtils.getUltimateTargetObject(((MultiDomainPModeProvider) pModeProvider).getCurrentPModeProvider());
        final Object domainLock = ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain());
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        final String gatewayName = pModeProvider.getGatewayParty().getName();
        final String deletedPartyName = parties.stream().map(Party::getName).filter(name -> !gatewayName.equals(name)).findFirst().orElseThrow();
        final CountDownLatch refreshEntered = new CountDownLatch(1);
        final CountDownLatch resumeRefresh = new CountDownLatch(1);
        final AtomicReference<Thread> writerThread = new AtomicReference<>();
        final AtomicReference<Thread> deletionThread = new AtomicReference<>();
        final AtomicBoolean refreshObserved = new AtomicBoolean();
        final AtomicBoolean abortRefresh = new AtomicBoolean();
        final MethodInterceptor observeRefresh = invocation -> {
            if (Thread.currentThread() == writerThread.get() && "readEager".equals(invocation.getMethod().getName())
                    && refreshObserved.compareAndSet(false, true)) {
                assertTrue(Thread.holdsLock(domainLock));
                assertNull(ReflectionTestUtils.getField(provider, "configuration"));
                refreshEntered.countDown();
                assertTrue(resumeRefresh.await(10, TimeUnit.SECONDS));
                if (abortRefresh.get()) {
                    throw new IllegalStateException("Abort test writer before completing the proven provider/domain monitor cycle");
                }
            }
            return invocation.proceed();
        };
        final Advised proxy = (Advised) configurationDAO;
        proxy.addAdvice(0, observeRefresh);
        CompletableFuture<?> writer = null;
        CompletableFuture<?> deletion = null;
        try {
            writer = submitOperation(() -> {
                writerThread.set(Thread.currentThread());
                return operation.call();
            });
            assertTrue(refreshEntered.await(10, TimeUnit.SECONDS));
            deletion = submitOperation(() -> {
                deletionThread.set(Thread.currentThread());
                deletePmodePartiesCommand.execute(Map.of(CommandProperty.PMODE_PARTY_NAMES, deletedPartyName));
                return null;
            });
            await().atMost(5, TimeUnit.SECONDS).until(() -> {
                final Thread worker = deletionThread.get();
                if (worker == null) {
                    return false;
                }
                final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(worker.getId());
                return info != null && info.getThreadState() == Thread.State.BLOCKED
                        && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(domainLock)
                        && info.getLockOwnerId() == writerThread.get().getId();
            });
            final ThreadInfo deletionInfo = ManagementFactory.getThreadMXBean().getThreadInfo(
                    new long[]{deletionThread.get().getId()}, true, true)[0];
            final boolean holdsProviderMonitor = Arrays.stream(deletionInfo.getLockedMonitors())
                    .anyMatch(monitor -> monitor.getIdentityHashCode() == System.identityHashCode(provider));
            abortRefresh.set(holdsProviderMonitor);
            assertFalse(holdsProviderMonitor,
                    "Cluster deletion must wait for the domain monitor before owning the provider monitor; otherwise upload deadlocks in onAfterPModeUpdate");
            resumeRefresh.countDown();
            writer.get(10, TimeUnit.SECONDS);
            deletion.get(10, TimeUnit.SECONDS);
            assertNull(pModeProvider.getPartyByName(deletedPartyName));
            assertNotNull(configurationDAO.readEager().getBusinessProcesses().getParties().stream()
                    .filter(party -> deletedPartyName.equals(party.getName())).findFirst().orElse(null),
                    "The cluster command changes the local cache, not the persisted PMode");
        } finally {
            // Any setup/assertion failure must also let the writer roll back rather than enter the second monitor.
            abortRefresh.set(true);
            resumeRefresh.countDown();
            try {
                try {
                    joinAndLogFailure(writer, "PMode writer during cluster deletion");
                } finally {
                    joinAndLogFailure(deletion, "Cluster party deletion");
                }
            } finally {
                proxy.removeAdvice(observeRefresh);
            }
        }
    }

    /** Checks completion itself, rather than assuming a returned transactional method has committed. */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void uploadHoldsMonitorThroughCompletion(boolean serviceUpload, boolean rejectCommit) throws Exception {
        final Object lock = ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain());
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        final String originalEndpoint = pModeProvider.getGatewayParty().getEndpoint();
        final byte[] changedPmode = changedGatewayEndpoint();
        final IllegalStateException rejection = new IllegalStateException("EDELIVERY-17629: reject before commit");
        final AtomicBoolean beforeCommitReached = new AtomicBoolean();
        final AtomicBoolean monitorHeldAtCompletion = new AtomicBoolean();
        final AtomicReference<Integer> completion = new AtomicReference<>();
        final Thread testThread = Thread.currentThread();
        final MethodInterceptor observeFlush = invocation -> {
            final Object result = invocation.proceed();
            if (Thread.currentThread() == testThread && "flush".equals(invocation.getMethod().getName())) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        beforeCommitReached.set(true);
                        assertTrue(Thread.holdsLock(lock));
                        assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint(),
                                "Refresh must have loaded the changed configuration before transaction completion");
                        if (rejectCommit) {
                            throw rejection;
                        }
                    }

                    @Override
                    public void afterCompletion(int status) {
                        monitorHeldAtCompletion.set(Thread.holdsLock(lock));
                        completion.set(status);
                    }
                });
            }
            return result;
        };
        final Advised proxy = (Advised) configurationDAO;
        proxy.addAdvice(0, observeFlush);
        try {
            if (rejectCommit) {
                final RuntimeException error = assertThrows(RuntimeException.class, () -> upload(changedPmode, serviceUpload));
                LOG.info("Expected upload failure before commit; service entry [{}]", serviceUpload, error);
                assertSame(rejection, error, "Only the injected completion failure may satisfy this assertion");
            } else {
                upload(changedPmode, serviceUpload);
            }
        } finally {
            proxy.removeAdvice(observeFlush);
        }
        assertTrue(beforeCommitReached.get());
        assertTrue(monitorHeldAtCompletion.get(), "The domain monitor must remain owned through commit/rollback");
        assertEquals(rejectCommit ? TransactionSynchronization.STATUS_ROLLED_BACK : TransactionSynchronization.STATUS_COMMITTED,
                completion.get());
        if (rejectCommit) {
            assertConfigurationCachesInvalidated();
            assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
            assertEquals(originalEndpoint, configurationDAO.readEager().getParty().getEndpoint());
            assertEquals(originalEndpoint, pModeProvider.getGatewayParty().getEndpoint());
            upload(changedPmode, serviceUpload);
        }
        assertEquals("http://changed.example/msh", configurationDAO.readEager().getParty().getEndpoint());
        assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint());
    }

    /** Extends the Parties Save broker precedent to upload's own transaction and a failure inside the command. */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void uploadPublishesReloadOnlyAfterSuccessfulCommit(boolean serviceUpload, boolean failAfterSignal) throws Exception {
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        final String originalEndpoint = pModeProvider.getGatewayParty().getEndpoint();
        final byte[] changedPmode = changedGatewayEndpoint();
        final Object provider = AopTestUtils.getUltimateTargetObject(((MultiDomainPModeProvider) pModeProvider).getCurrentPModeProvider());
        final SignalService originalSignalService = (SignalService) ReflectionTestUtils.getField(provider, "signalService");
        final SignalService observedSignalService = Mockito.spy(originalSignalService);
        final IllegalStateException rejection = new IllegalStateException("EDELIVERY-17629: failure after refresh and signal enqueue");
        final AtomicBoolean signalObserved = new AtomicBoolean();
        final TransactionTemplate independentTransaction = new TransactionTemplate(pmodeTransactionManager);
        independentTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independentTransaction.setReadOnly(true);
        assertTrue(clusterJmsSender.isSessionTransacted());
        final boolean originalClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);

        // Same real broker and independent consumer as manualPartyRemovalPublishesReloadOnlyAfterCommit.
        setClusteredProperty(true);
        try (Connection connection = clusterJmsSender.getConnectionFactory().createConnection();
             Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
             MessageConsumer consumer = session.createConsumer(clusterCommandTopic,
                     Command.COMMAND + " = '" + Command.RELOAD_PMODE + "'")) {
            connection.start();
            Mockito.doAnswer(invocation -> {
                invocation.callRealMethod();
                signalObserved.set(true);
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(Thread.holdsLock(ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain())));
                assertTrue(TransactionSynchronizationManager.hasResource(clusterJmsSender.getConnectionFactory()));
                assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint());
                assertNotEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
                independentTransaction.executeWithoutResult(status -> {
                    assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
                    assertEquals(originalEndpoint, configurationDAO.readEager().getParty().getEndpoint());
                });
                assertNull(consumer.receive(500), "RELOAD_PMODE must remain invisible until the database commits");
                if (failAfterSignal) {
                    throw rejection;
                }
                return null;
            }).when(observedSignalService).signalPModeUpdate();

            ReflectionTestUtils.setField(provider, "signalService", observedSignalService);
            try {
                if (failAfterSignal) {
                    final RuntimeException error = assertThrows(RuntimeException.class, () -> upload(changedPmode, serviceUpload));
                    LOG.info("Expected upload failure after refresh and signal enqueue; service entry [{}]", serviceUpload, error);
                    assertSame(rejection, error);
                } else {
                    upload(changedPmode, serviceUpload);
                }
            } finally {
                ReflectionTestUtils.setField(provider, "signalService", originalSignalService);
            }
            assertTrue(signalObserved.get(), "The real signal enqueue must have completed");
            if (failAfterSignal) {
                assertConfigurationCachesInvalidated();
                assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
                assertEquals(originalEndpoint, configurationDAO.readEager().getParty().getEndpoint());
                assertEquals(originalEndpoint, pModeProvider.getGatewayParty().getEndpoint());
                assertNull(consumer.receive(500), "Rollback must discard the enqueued RELOAD_PMODE");
                upload(changedPmode, serviceUpload);
            }
            final Message committedSignal = consumer.receive(5000);
            assertNotNull(committedSignal, "Successful upload or retry must publish RELOAD_PMODE after commit");
            assertEquals(Command.RELOAD_PMODE, committedSignal.getStringProperty(Command.COMMAND));
            independentTransaction.executeWithoutResult(status -> {
                assertNotEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
                assertEquals("http://changed.example/msh", configurationDAO.readEager().getParty().getEndpoint());
            });
        } finally {
            setClusteredProperty(originalClustered);
        }
    }

    /** A successful nested call must not leave its refreshed configuration cached after the caller rolls back. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void outerRollbackInvalidatesSuccessfulPmodeUpdate(boolean throughPartiesSave) throws Exception {
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        final String originalEndpoint = pModeProvider.getGatewayParty().getEndpoint();
        final byte[] changedPmode = changedGatewayEndpoint();
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        final String gatewayName = pModeProvider.getGatewayParty().getName();
        for (Party party : parties) {
            if (gatewayName.equals(party.getName())) {
                party.setEndpoint("http://changed.example/msh");
            }
        }
        // This caller owns the enclosing transaction, so it also owns the monitor for its full lifetime.
        synchronized (ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain())) {
            new TransactionTemplate(pmodeTransactionManager).executeWithoutResult(status -> {
                if (throughPartiesSave) {
                    partyService.updateParties(parties, new HashMap<>());
                } else {
                    pModeProvider.updatePModes(changedPmode, "Outer transaction rollback");
                }
                assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint());
                assertNotEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
                status.setRollbackOnly();
            });
        }
        assertConfigurationCachesInvalidated();
        assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
        assertEquals(originalEndpoint, configurationDAO.readEager().getParty().getEndpoint());
        assertEquals(originalEndpoint, pModeProvider.getGatewayParty().getEndpoint());
        pModeProvider.updatePModes(changedPmode, "Retry after outer rollback");
        assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint());
    }

    @Test
    void realRetentionMustNotInvertConnectionAndMonitor() throws Exception {
        pmodeWriterMustNotBlockConnectionOwnerAtDomainMonitor("retention-service", 1, 1);
    }

    @Test
    void realTestingPageMustNotInvertConnectionAndMonitor() throws Exception {
        pmodeWriterMustNotBlockConnectionOwnerAtDomainMonitor("testing-page", 1, 1);
    }

    @Test
    void realClusterListenerMustNotInvertConnectionAndMonitor() throws Exception {
        pmodeWriterMustNotBlockConnectionOwnerAtDomainMonitor("cluster-listener", 1, 1);
    }

    @Test
    void realIncomingPolicyMustNotInvertConnectionAndMonitor() throws Exception {
        pmodeWriterMustNotBlockConnectionOwnerAtDomainMonitor("incoming-policy", 1, 1);
    }

    /**
     * Guards against a resource cycle independent of SQL row locks: real fragment submissions own JDBC connections
     * before discovery, so PMode writers must not wait for those connections while owning the monitor. The writers
     * use the application entry points without a test-created enclosing transaction. The pool is expanded only
     * during cleanup, after checking for a cycle, so failures do not strand workers in the suite.
     * One reader on a pool of one connection exposes the writer's first connection request. One reader on a pool
     * of two leaves the writer exactly one connection, so only a further connection request under the monitor
     * (Save's separate certificate transaction) can create the cycle. As many readers as connections saturate the pool.
     */
    @ParameterizedTest(name = "Connection-pool contention: {0}, readers [{1}], pool [{2}]")
    @CsvSource({"upload,1,1", "restore,1,1", "save,1,1", "save,1,2", "upload,2,2", "restore,2,2", "save,2,2", "refresh,1,1"})
    void pmodeWriterMustNotBlockConnectionOwnerAtDomainMonitor(String writerKind, int readers, int poolSize) throws Exception {
        final long archivedId = prepareArchivedPMode();
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        final Domain domain = domainContextProvider.getCurrentDomain();
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        final Object domainLock = ConfigurationLockContainer.getForDomain(domain);
        final HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        final int originalMax = pool.getMaximumPoolSize();
        final int originalMin = pool.getMinimumIdle();
        final String discoveryProperty = "domibus.dynamicdiscovery.useDynamicDiscovery";
        final boolean originalDiscovery = domibusPropertyProvider.getBooleanProperty(discoveryProperty);
        final ExecutorService workers = Executors.newFixedThreadPool(readers + 1);
        final Set<Thread> readerThreads = ConcurrentHashMap.newKeySet();
        final AtomicReference<Thread> writerThread = new AtomicReference<>();
        final CountDownLatch connectionsHeld = new CountDownLatch(readers);
        final CountDownLatch resumeReaders = new CountDownLatch(1);
        final CountDownLatch archiveRead = new CountDownLatch(1);
        final CountDownLatch resumeRestore = new CountDownLatch(1);
        final AtomicBoolean cycle = new AtomicBoolean();
        final CountDownLatch flowReady = new CountDownLatch(1);
        final CountDownLatch resumeFlow = new CountDownLatch(1);
        final AtomicBoolean actualFlowReached = new AtomicBoolean();
        final AtomicBoolean dynamicReloadReached = new AtomicBoolean();
        final String originalEncryption = domibusPropertyProvider.getProperty("domibus.security.encryption.enabled");
        final AtomicReference<String> expiredParty = new AtomicReference<>();
        final RuntimeException stopReader = new RuntimeException("Stop test fragment after real PMode resolution; roll back its transaction");
        final Advised providerProxy = (Advised) pModeProvider;
        final Advised serviceProxy = (Advised) pModeService;
        final MethodInterceptor readerProbe = invocation -> {
            if (Thread.currentThread() == writerThread.get()) {
                if ("retention-service".equals(writerKind) && "removePartiesAndPersist".equals(invocation.getMethod().getName())) {
                    assertEquals(List.of(expiredParty.get()), invocation.getArguments()[0]);
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    actualFlowReached.set(true);
                    flowReady.countDown();
                    assertTrue(resumeFlow.await(15, TimeUnit.SECONDS));
                }
                if ("cluster-listener".equals(writerKind) && "removeParties".equals(invocation.getMethod().getName())) {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Real listener must supply its transaction");
                    actualFlowReached.set(true);
                }
                if ("incoming-policy".equals(writerKind) && "findUserMessageExchangeContext".equals(invocation.getMethod().getName())) {
                    actualFlowReached.set(true);
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections(), "Earlier SOAP conversion SQL must have released its connection");
                    flowReady.countDown();
                    assertTrue(resumeFlow.await(15, TimeUnit.SECONDS));
                    LOG.info("Incoming policy reaches PMode: transaction active [{}], pool active [{}]",
                            TransactionSynchronizationManager.isActualTransactionActive(), pool.getHikariPoolMXBean().getActiveConnections());
                }
            }
            if (!readerThreads.contains(Thread.currentThread())
                    || !"findUserMessageExchangeContext".equals(invocation.getMethod().getName())) {
                return invocation.proceed();
            }
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            // The real uniqueness SELECT has already borrowed the transaction's connection; the probe does no SQL.
            assertTrue(pool.getHikariPoolMXBean().getActiveConnections() >= readers - connectionsHeld.getCount() + 1);
            connectionsHeld.countDown();
            assertTrue(resumeReaders.await(15, TimeUnit.SECONDS));
            try {
                return invocation.proceed(); // includes the real getDynamicProcesses monitor acquisition
            } finally {
                // The fixture has no matching dynamic process; no fragment persistence is needed for this probe.
                throw stopReader;
            }
        };
        final MethodInterceptor restoreProbe = invocation -> {
            if ("restore".equals(writerKind) && Thread.currentThread() == writerThread.get()
                    && "updatePModeFile".equals(invocation.getMethod().getName())) {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Archive read must have completed");
                archiveRead.countDown();
                assertTrue(resumeRestore.await(15, TimeUnit.SECONDS));
            }
            return invocation.proceed();
        };
        final MethodInterceptor incomingReloadProbe = invocation -> {
            if (Thread.currentThread() == writerThread.get() && "readEager".equals(invocation.getMethod().getName())
                    && Arrays.stream(Thread.currentThread().getStackTrace()).anyMatch(frame -> "getDynamicProcesses".equals(frame.getMethodName()))) {
                dynamicReloadReached.set(true);
                LOG.info("Incoming getDynamicProcesses reload: monitor [{}], transaction [{}], active connections [{}]",
                        Thread.holdsLock(domainLock), TransactionSynchronizationManager.isActualTransactionActive(), pool.getHikariPoolMXBean().getActiveConnections());
            }
            return invocation.proceed();
        };
        final Advised configurationProxy = (Advised) configurationDAO;
        final List<Future<?>> readerFutures = new ArrayList<>();
        Future<?> writer = null;
        try {
            domibusPropertyProvider.setBooleanProperty(domain, discoveryProperty, true);
            if ("retention-service".equals(writerKind)) {
                expiredParty.set(createIncomingDynamicPartyForRetention());
            }
            if ("testing-page".equals(writerKind) || "cluster-listener".equals(writerKind)) {
                invalidateThroughFailedUpload();
            }
            if ("incoming-policy".equals(writerKind)) {
                uploadPMode(SERVICE_PORT);
                domibusPropertyProvider.setBooleanProperty("domibus.security.encryption.enabled", false);
            }
            configurationProxy.addAdvice(0, incomingReloadProbe);
            providerProxy.addAdvice(0, readerProbe);
            serviceProxy.addAdvice(0, restoreProbe);
            pool.setMinimumIdle(0);
            pool.setMaximumPoolSize(poolSize);
            pool.getHikariPoolMXBean().softEvictConnections();
            await().atMost(10, TimeUnit.SECONDS).until(() -> pool.getHikariPoolMXBean().getTotalConnections() <= poolSize
                    && pool.getHikariPoolMXBean().getActiveConnections() == 0);
            final Callable<Void> write = () -> {
                writerThread.set(Thread.currentThread());
                if ("retention-service".equals(writerKind)) {
                    partyService.removeDynamicPartiesOlderThan(new java.util.Date(System.currentTimeMillis() + 86400000L));
                    assertNull(pModeProvider.getPartyByName(expiredParty.get()));
                } else if ("testing-page".equals(writerKind)) {
                    assertNotNull(testingResource.getSenderParty());
                    actualFlowReached.set(true);
                } else if ("cluster-listener".equals(writerKind)) {
                    final org.apache.activemq.command.ActiveMQTextMessage command = new org.apache.activemq.command.ActiveMQTextMessage();
                    command.setStringProperty(Command.COMMAND, Command.DELETE_PMODE_PARTIES);
                    command.setStringProperty(eu.domibus.messaging.MessageConstants.DOMAIN, domain.getCode());
                    command.setStringProperty(CommandProperty.ORIGIN_SERVER, "17629-peer-node");
                    command.setStringProperty(CommandProperty.PMODE_PARTY_NAMES, "red_gw");
                    controllerListener.onMessage(command);
                } else if ("incoming-policy".equals(writerKind)) {
                    final org.apache.cxf.binding.soap.SoapMessage message = soapSampleUtil.createSoapMessage("SOAPMessage2.xml", UUID.randomUUID() + "@domibus.eu");
                    final String xml = getResourceFromClasspathAsString("dataset/as4/SOAPMessage2.xml")
                            .replace("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu")
                            .replace(">domibus-blue</eb:PartyId>", ">17629-unknown-sender</eb:PartyId>");
                    message.setContent(javax.xml.stream.XMLStreamReader.class, javax.xml.stream.XMLInputFactory.newInstance()
                            .createXMLStreamReader(new java.io.StringReader(xml)));
                    message.setContent(InputStream.class, new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    final org.apache.cxf.interceptor.Fault fault = assertThrows(org.apache.cxf.interceptor.Fault.class, () -> incomingPolicy.handleMessage(message));
                    assertInstanceOf(eu.domibus.core.ebms3.EbMS3Exception.class, fault.getCause());
                    assertTrue(dynamicReloadReached.get(), "The incoming SOAP flow must reach getDynamicProcesses and refresh before rejecting the unknown sender");
                } else if ("refresh".equals(writerKind)) {
                    pModeProvider.refresh();
                } else if ("save".equals(writerKind)) {
                    partyService.updateParties(parties, new HashMap<>());
                } else if ("restore".equals(writerKind)) {
                    restoreArchivedPMode(archivedId);
                } else {
                    upload(pmode, false);
                }
                return null;
            };
            if ("retention-service".equals(writerKind) || "incoming-policy".equals(writerKind)) {
                writer = submitPoolWorker(workers, domain, auth, write);
                assertTrue(flowReady.await(10, TimeUnit.SECONDS), "Real flow must reach the pre-monitor probe");
            }
            if ("restore".equals(writerKind)) {
                writer = submitPoolWorker(workers, domain, auth, write);
                assertTrue(archiveRead.await(10, TimeUnit.SECONDS));
            }
            for (int reader = 0; reader < readers; reader++) {
                readerFutures.add(submitPoolWorker(workers, domain, auth, () -> {
                    readerThreads.add(Thread.currentThread());
                    final UserMessage message = new MessageTestUtility().createSampleDefaultUserMessage();
                    message.setMessageId("pool-cycle-" + UUID.randomUUID());
                    final MSHRoleEntity role = new MSHRoleEntity();
                    role.setRole(MSHRole.SENDING);
                    message.setMshRole(role);
                    message.getPartyInfo().getTo().getToPartyId().setValue("unknown-pool-cycle-recipient");
                    final RuntimeException failure = assertThrows(RuntimeException.class,
                            () -> messageSubmitter.submitMessageFragment(message, null, null, "pool-cycle-test", eu.domibus.api.model.ProcessingType.PUSH));
                    assertSame(stopReader, failure, "Only the controlled post-resolution rollback is expected");
                    return null;
                }));
            }
            assertTrue(connectionsHeld.await(10, TimeUnit.SECONDS), "Real fragment submissions must reach PMode with JDBC connections");
            if (writer == null) {
                writer = submitPoolWorker(workers, domain, auth, write);
            } else {
                resumeRestore.countDown();
                resumeFlow.countDown();
            }
            final Future<?> runningWriter = writer;
            await().atMost(10, TimeUnit.SECONDS).until(() -> runningWriter.isDone()
                    || pool.getHikariPoolMXBean().getThreadsAwaitingConnection() > 0);
            resumeReaders.countDown();
            await().atMost(10, TimeUnit.SECONDS).until(() -> {
                final ThreadInfo writing = ManagementFactory.getThreadMXBean().getThreadInfo(new long[]{writerThread.get().getId()}, true, true)[0];
                final boolean readerBlockedByWriter = readerThreads.stream().anyMatch(readerThread -> {
                    final ThreadInfo reading = ManagementFactory.getThreadMXBean().getThreadInfo(readerThread.getId(), 40);
                    return reading != null && writing != null && reading.getThreadState() == Thread.State.BLOCKED
                            && reading.getLockOwnerId() == writing.getThreadId()
                            && reading.getLockInfo().getIdentityHashCode() == System.identityHashCode(domainLock)
                            && Arrays.stream(reading.getStackTrace()).anyMatch(frame -> (frame.getMethodName().equals("getDynamicProcesses")
                                    || frame.getMethodName().equals("doGetConfiguration")));
                });
                cycle.set(readerBlockedByWriter && writing != null
                        && Arrays.stream(writing.getLockedMonitors()).anyMatch(lock -> lock.getIdentityHashCode() == System.identityHashCode(domainLock))
                        && Arrays.stream(writing.getStackTrace()).anyMatch(frame -> frame.getClassName().contains("HikariPool") && frame.getMethodName().equals("getConnection"))
                        && pool.getHikariPoolMXBean().getActiveConnections() == poolSize
                        && pool.getHikariPoolMXBean().getIdleConnections() == 0
                        && pool.getHikariPoolMXBean().getThreadsAwaitingConnection() > 0);
                return cycle.get() || (runningWriter.isDone() && readerFutures.stream().allMatch(Future::isDone));
            });
            LOG.info("Monitor/pool cycle [{}] for [{}], readers [{}], pool [{}]: active [{}], idle [{}], waiting [{}]; writer [{}]",
                    cycle.get(), writerKind, readers, poolSize,
                    pool.getHikariPoolMXBean().getActiveConnections(), pool.getHikariPoolMXBean().getIdleConnections(),
                    pool.getHikariPoolMXBean().getThreadsAwaitingConnection(),
                    ManagementFactory.getThreadMXBean().getThreadInfo(writerThread.get().getId(), 40));
        } finally {
            pool.setMaximumPoolSize(originalMax);
            pool.setMinimumIdle(originalMin);
            resumeReaders.countDown();
            resumeRestore.countDown();
            resumeFlow.countDown();
            try {
                // A borrower triggers pool expansion immediately; changing the limits alone waits for housekeeping.
                try (java.sql.Connection ignored = pool.getConnection()) {
                    // The extra connection breaks the observed cycle without waiting for the writer's timeout.
                }
                try {
                    if (writer != null) writer.get(40, TimeUnit.SECONDS);
                } finally {
                    for (Future<?> reader : readerFutures) {
                        reader.get(40, TimeUnit.SECONDS);
                    }
                }
            } finally {
                workers.shutdownNow();
                assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
                configurationProxy.removeAdvice(incomingReloadProbe);
                providerProxy.removeAdvice(readerProbe);
                serviceProxy.removeAdvice(restoreProbe);
                if (expiredParty.get() != null) {
                    partyService.removeDynamicPartiesOlderThan(new java.util.Date(System.currentTimeMillis() + 86400000L));
                }
                domibusPropertyProvider.setProperty("domibus.security.encryption.enabled", originalEncryption);
                domibusPropertyProvider.setBooleanProperty(domain, discoveryProperty, originalDiscovery);
            }
        }
        if (List.of("retention-service", "testing-page", "cluster-listener", "incoming-policy").contains(writerKind)) {
            assertTrue(actualFlowReached.get(), "Real entry point was not reached");
        }
        if ("cluster-listener".equals(writerKind)) {
            // onMessage clears its thread's domain on exit; verify from the caller's domain context after completion.
            assertNull(pModeProvider.getPartyByName("red_gw"), "The cluster command must evict the cached party");
            assertTrue(configurationDAO.readEager().getBusinessProcesses().getParties().stream()
                    .anyMatch(party -> "red_gw".equals(party.getName())),
                    "Committing the listener transaction must not persist cache-only removal");
        }
        assertFalse(cycle.get(), "PMode writer owns the domain monitor while waiting for a connection held by a submission blocked on that monitor");
    }

    private void uploadIncomingDynamicPMode() throws Exception {
        String xml = getResourceFromClasspathAsString("dataset/pmode/PModeTemplate.xml");
        xml = xml.replace("</businessProcesses>", """
                <process name="tc1DynamicProcess" agreement="" binding="push" initiatorRole="defaultSenderRole" mep="oneway" responderRole="defaultReceiverRole">
                    <responderParties><responderParty name="blue_gw"/></responderParties>
                    <legs><leg name="pushTestcase1tc1Action"/></legs>
                </process></businessProcesses>
                """);
        pModeService.updatePModeFile(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8), "Real retention setup");
    }

    private String createIncomingDynamicPartyForRetention() throws Exception {
        uploadIncomingDynamicPMode();
        final UserMessage message = new MessageTestUtility().createSampleDefaultUserMessage();
        message.getPartyInfo().getTo().getToPartyId().setValue("domibus-blue");
        message.getPartyInfo().getFrom().getFromPartyId().setValue("17629-expired-incoming-party");
        message.setMessageId(UUID.randomUUID() + "@domibus.eu");
        final String party = pModeProvider.findUserMessageExchangeContext(message, MSHRole.RECEIVING,
                eu.domibus.api.model.ProcessingType.PUSH, null, eu.domibus.api.model.DynamicDiscoveryValueSource.PARTY_TO).getSenderParty();
        assertTrue(pModeProvider.getPartyByName(party).isDynamic());
        assertTrue(dynamicPartyDao.findDynamicParties().stream().anyMatch(value -> party.equals(value.getName())));
        return party;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void retentionFailureRollsBackRowsAndInvalidatesCache(boolean failAtCommit) throws Exception {
        final Domain domain = domainContextProvider.getCurrentDomain();
        final boolean discoveryEnabled = domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY);
        final RuntimeException failure = new IllegalStateException("Injected retention failure");
        final AtomicBoolean rolledBackUnderMonitor = new AtomicBoolean();
        final Advised daoProxy = (Advised) dynamicPartyDao;
        final MethodInterceptor rejectRemoval = invocation -> {
            final Object result = invocation.proceed();
            if ("deleteByName".equals(invocation.getMethod().getName())) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        if (failAtCommit) throw failure;
                    }

                    @Override
                    public void afterCompletion(int status) {
                        rolledBackUnderMonitor.set(status == STATUS_ROLLED_BACK
                                && Thread.holdsLock(ConfigurationLockContainer.getForDomain(domain)));
                    }
                });
                if (!failAtCommit) throw failure;
            }
            return result;
        };
        try {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, true);
            final String party = createIncomingDynamicPartyForRetention();
            daoProxy.addAdvice(0, rejectRemoval);
            try {
                final RuntimeException reported = assertThrows(RuntimeException.class,
                        () -> partyService.removeDynamicPartiesOlderThan(new java.util.Date(System.currentTimeMillis() + 86400000L)));
                assertTrue(reported == failure || org.apache.commons.lang3.exception.ExceptionUtils.getThrowableList(reported).contains(failure));
            } finally {
                daoProxy.removeAdvice(rejectRemoval);
            }
            assertTrue(rolledBackUnderMonitor.get(), "Retention rollback must finish before releasing the monitor");
            assertConfigurationCachesInvalidated();
            assertNotNull(dynamicPartyDao.findAnyByName(party), "Failed retention must preserve the persisted party");
            assertNotNull(pModeProvider.getPartyByName(party), "Reload must recover the rolled-back party");
            partyService.removeDynamicPartiesOlderThan(new java.util.Date(System.currentTimeMillis() + 86400000L));
            assertNull(dynamicPartyDao.findAnyByName(party));
            assertNull(pModeProvider.getPartyByName(party));
        } finally {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, discoveryEnabled);
        }
    }

    @Test
    void incomingRegistrationRetriesAnOwnedTransactionAfterOptimisticCommitFailure() throws Exception {
        final Domain domain = domainContextProvider.getCurrentDomain();
        final boolean discoveryEnabled = domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY);
        final String encryptionEnabled = domibusPropertyProvider.getProperty("domibus.security.encryption.enabled");
        final java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        final List<Integer> completions = new ArrayList<>();
        final Advised daoProxy = (Advised) dynamicPartyDao;
        final MethodInterceptor conflictAtFirstCommit = invocation -> {
            final Object result = invocation.proceed();
            if ("persistDynamicParty".equals(invocation.getMethod().getName())) {
                final int attempt = attempts.incrementAndGet();
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        if (attempt == 1) throw new jakarta.persistence.OptimisticLockException("Injected concurrent party update");
                    }

                    @Override
                    public void afterCompletion(int status) {
                        assertTrue(Thread.holdsLock(ConfigurationLockContainer.getForDomain(domain)));
                        completions.add(status);
                    }
                });
            }
            return result;
        };
        try {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, true);
            domibusPropertyProvider.setBooleanProperty("domibus.security.encryption.enabled", false);
            uploadIncomingDynamicPMode();
            final String messageId = UUID.randomUUID() + "@domibus.eu";
            final org.apache.cxf.binding.soap.SoapMessage message = soapSampleUtil.createSoapMessage("SOAPMessage2.xml", messageId);
            final String xml = getResourceFromClasspathAsString("dataset/as4/SOAPMessage2.xml")
                    .replace("MESSAGE_ID", messageId)
                    .replace(">domibus-blue</eb:PartyId>", ">17629-retried-incoming-party</eb:PartyId>")
                    .replace(">domibus-red</eb:PartyId>", ">domibus-blue</eb:PartyId>");
            message.setContent(javax.xml.stream.XMLStreamReader.class,
                    javax.xml.stream.XMLInputFactory.newFactory().createXMLStreamReader(new java.io.StringReader(xml)));
            message.setContent(InputStream.class, new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            daoProxy.addAdvice(0, conflictAtFirstCommit);
            try {
                incomingPolicy.handleMessage(message);
            } finally {
                daoProxy.removeAdvice(conflictAtFirstCommit);
            }
            assertEquals(2, attempts.get(), "A failed owned transaction must not poison the retry");
            assertEquals(List.of(TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_COMMITTED), completions);
            final List<eu.domibus.common.model.parties.DynamicParty> parties = dynamicPartyDao.findDynamicParties();
            assertEquals(1, parties.size());
            assertNotNull(pModeProvider.getPartyByName(parties.get(0).getName()));
        } finally {
            domibusPropertyProvider.setProperty("domibus.security.encryption.enabled", encryptionEnabled);
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, discoveryEnabled);
        }
    }

    /** A real incoming registration rejection must remain available when transaction completion also fails. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void incomingCheckedExceptionPreservedOnCommitFailure(boolean rejectCommit) throws Exception {
        final Domain domain = domainContextProvider.getCurrentDomain();
        final boolean discoveryEnabled = domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY);
        final Object lock = ConfigurationLockContainer.getForDomain(domain);
        final UserMessage message = new MessageTestUtility().createSampleDefaultUserMessage();
        message.getPartyInfo().getTo().getToPartyId().setValue("domibus-blue");
        message.getPartyInfo().getFrom().getFromPartyId().setValue("17629-rejected-incoming-party");
        message.setMessageId(UUID.randomUUID() + "@domibus.eu");
        final String partyName = dynamicPartyNameGenerator.generatePartyName(
                message.getPartyInfo().getFrom().getFromPartyId().getValue(),
                message.getPartyInfo().getFrom().getFromPartyId().getType());
        final RuntimeException commitFailure = new IllegalStateException("Injected commit failure after incoming registration rejection");
        final AtomicReference<Integer> completion = new AtomicReference<>();
        final AtomicBoolean completedUnderMonitor = new AtomicBoolean();
        final Advised daoProxy = (Advised) dynamicPartyDao;
        final MethodInterceptor observeOwnerLookup = invocation -> {
            final Object result = invocation.proceed();
            if ("findAnyByName".equals(invocation.getMethod().getName()) && partyName.equals(invocation.getArguments()[0])) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        if (rejectCommit) throw commitFailure;
                    }

                    @Override
                    public void afterCompletion(int status) {
                        completion.set(status);
                        completedUnderMonitor.set(Thread.holdsLock(lock));
                    }
                });
            }
            return result;
        };
        try {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, true);
            uploadIncomingDynamicPMode();
            final String xml = new String(pModeService.getPModeFile(pModeProvider.getCurrentPmode().getId()), java.nio.charset.StandardCharsets.UTF_8)
                    .replace("</parties>", "<party name=\"" + partyName + "\" endpoint=\"http://static.example/msh\">"
                            + "<identifier partyId=\"existing-static-owner\" partyIdType=\"partyTypeUrn\"/></party></parties>");
            pModeService.updatePModeFile(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8), "Incoming registration name conflict");
            final CachingPModeProvider provider = (CachingPModeProvider) ((MultiDomainPModeProvider) pModeProvider).getCurrentPModeProvider();
            final Configuration configuration = provider.getConfiguration();
            final eu.domibus.common.model.configuration.Party owner = pModeProvider.getPartyByName(partyName);
            assertNotNull(owner);
            // As in incomingGeneratedNameRejectsPersistedStaticOwner: another node can have a stale local party list.
            configuration.getBusinessProcesses().removeParty(owner);
            assertNull(pModeProvider.getPartyByName(partyName));
            assertNotNull(dynamicPartyDao.findAnyByName(partyName));
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            final Exception reported;
            daoProxy.addAdvice(0, observeOwnerLookup);
            try {
                reported = assertThrows(Exception.class, () -> pModeProvider.findUserMessageExchangeContext(message, MSHRole.RECEIVING,
                        eu.domibus.api.model.ProcessingType.PUSH, null, eu.domibus.api.model.DynamicDiscoveryValueSource.PARTY_TO));
                LOG.info("Expected incoming registration rejection; commit rejected [{}]", rejectCommit, reported);
            } finally {
                daoProxy.removeAdvice(observeOwnerLookup);
            }
            assertEquals(rejectCommit ? TransactionSynchronization.STATUS_ROLLED_BACK : TransactionSynchronization.STATUS_COMMITTED, completion.get());
            assertTrue(completedUnderMonitor.get(), "Transaction completion must retain the domain monitor");
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if (rejectCommit) {
                assertSame(commitFailure, reported);
                assertConfigurationCachesInvalidated();
            } else {
                assertSame(configuration, provider.getConfiguration(), "A checked rejection alone must not invalidate the PMode");
            }
            assertNull(dynamicPartyDao.findDynamicParty(partyName));
            assertEquals(owner.getEntityId(), dynamicPartyDao.findAnyByName(partyName).getEntityId());
            if (rejectCommit) {
                assertEquals(1, reported.getSuppressed().length, "Commit failure must retain the checked registration rejection");
            }
            final EbMS3Exception businessFailure = assertInstanceOf(EbMS3Exception.class, rejectCommit ? reported.getSuppressed()[0] : reported);
            assertEquals(eu.domibus.common.ErrorCode.EbMS3ErrorCode.EBMS_0003, businessFailure.getEbMS3ErrorCode());
            assertEquals(message.getMessageId(), businessFailure.getRefToMessageId());
            assertTrue(businessFailure.getMessage().contains("Party name [" + partyName + "] is already used in persistence"));
        } finally {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, discoveryEnabled);
        }
    }

    private void invalidateThroughFailedUpload() throws Exception {
        final RuntimeException rejection = new IllegalStateException("Injected failure before PMode commit");
        final Advised proxy = (Advised) configurationDAO;
        final MethodInterceptor rejectCommit = invocation -> {
            final Object result = invocation.proceed();
            if ("flush".equals(invocation.getMethod().getName())) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) { throw rejection; }
                });
            }
            return result;
        };
        proxy.addAdvice(0, rejectCommit);
        try {
            assertSame(rejection, assertThrows(RuntimeException.class,
                    () -> pModeService.updatePModeFile(changedGatewayEndpoint(), "Expected rollback before cold read")));
        } finally {
            proxy.removeAdvice(rejectCommit);
        }
        assertConfigurationCachesInvalidated();
    }

    /** Characterizes REQUIRED participation: catching a reload failure cannot make the outer transaction committable. */
    @Test
    void caughtRefreshFailureMarksEnclosingTransactionRollbackOnly() {
        final RuntimeException failure = new IllegalStateException("Injected configuration reload failure");
        final AtomicBoolean reached = new AtomicBoolean();
        final Advised daoProxy = (Advised) configurationDAO;
        final MethodInterceptor rejectReload = invocation -> {
            if ("readEager".equals(invocation.getMethod().getName())) {
                reached.set(true);
                throw failure;
            }
            return invocation.proceed();
        };
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        daoProxy.addAdvice(0, rejectReload);
        try {
            assertThrows(org.springframework.transaction.UnexpectedRollbackException.class,
                    () -> new TransactionTemplate(pmodeTransactionManager).execute(status -> {
                        assertSame(failure, assertThrows(RuntimeException.class, pModeProvider::refresh));
                        assertTrue(status.isRollbackOnly());
                        assertConfigurationCachesInvalidated();
                        return null;
                    }));
        } finally {
            daoProxy.removeAdvice(rejectReload);
        }
        assertTrue(reached.get());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
        assertDoesNotThrow(pModeProvider::refresh);
    }

    /** Real database rollback followed by a transaction-manager error must still run the cleanup callback. */
    @Test
    void rollbackFailureStillInvokesCleanupUnderMonitor() throws Exception {
        final Object lock = ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain());
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        final String originalEndpoint = pModeProvider.getGatewayParty().getEndpoint();
        final byte[] changed = changedGatewayEndpoint();
        final RuntimeException workFailure = new IllegalStateException("Injected work failure");
        final RuntimeException rollbackFailure = new org.springframework.transaction.TransactionSystemException("Injected rollback reporting failure");
        final RuntimeException cleanupFailure = new IllegalStateException("Injected cleanup reporting failure");
        final AtomicBoolean rolledBack = new AtomicBoolean();
        final AtomicBoolean cleanupCalled = new AtomicBoolean();
        final Object target = AopTestUtils.getUltimateTargetObject(synchronizedTransactions);
        final Object originalManager = ReflectionTestUtils.getField(target, "transactionManager");
        final PlatformTransactionManager failingManager = Mockito.mock(PlatformTransactionManager.class,
                org.mockito.AdditionalAnswers.delegatesTo(pmodeTransactionManager));
        Mockito.doAnswer(invocation -> {
            pmodeTransactionManager.rollback(invocation.getArgument(0));
            rolledBack.set(true);
            throw rollbackFailure;
        }).when(failingManager).rollback(Mockito.any());
        ReflectionTestUtils.setField(target, "transactionManager", failingManager);
        try {
            final RuntimeException reported = assertThrows(RuntimeException.class, () -> synchronizedTransactions.execute(lock, () -> {
                pModeProvider.updatePModes(changed, "Rollback error probe");
                throw workFailure;
            }, () -> {
                assertTrue(Thread.holdsLock(lock));
                cleanupCalled.set(true);
                pModeProvider.invalidateConfiguration();
                throw cleanupFailure;
            }));
            assertSame(workFailure, reported);
            assertTrue(Arrays.asList(reported.getSuppressed()).contains(rollbackFailure));
            assertTrue(Arrays.asList(reported.getSuppressed()).contains(cleanupFailure));
        } finally {
            ReflectionTestUtils.setField(target, "transactionManager", originalManager);
        }
        assertTrue(rolledBack.get(), "The test must execute the real database rollback");
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertEquals(originalEndpoint, configurationDAO.readEager().getParty().getEndpoint());
        assertEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
        assertTrue(cleanupCalled.get(), "Rollback failure must not skip the caller's cleanup callback");
    }

    /** A certificate table synchronization failure does not roll back the committed PMode update. */
    @Test
    void certificateSynchronizationFailureAfterCommitRetainsSavedPmode() throws Exception {
        final Object lock = ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain());
        final long originalVersion = pModeProvider.getCurrentPmode().getId();
        final List<Party> parties = partyService.getParties(null, null, null, null, null, 0, Integer.MAX_VALUE);
        final String gateway = pModeProvider.getGatewayParty().getName();
        parties.stream().filter(party -> gateway.equals(party.getName()))
                .forEach(party -> party.setEndpoint("http://saved.example/msh"));
        final RuntimeException rejection = new IllegalStateException("Injected certificate synchronization failure");
        final AtomicBoolean reached = new AtomicBoolean();
        final AtomicReference<Integer> certificateCompletion = new AtomicReference<>();
        final MethodInterceptor failCertificateWrite = invocation -> {
            if (!"removeUnusedCertificates".equals(invocation.getMethod().getName())) return invocation.proceed();
            reached.set(true);
            assertFalse(Thread.holdsLock(lock));
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            // This is the separate certificate transaction; it must see the already committed PMode.
            assertEquals("http://saved.example/msh", configurationDAO.readEager().getParty().getEndpoint());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) { certificateCompletion.set(status); }
            });
            invocation.proceed(); // real certificate SQL, rolled back when the injected failure escapes
            throw rejection;
        };
        final Advised proxy = (Advised) certificateDao;
        proxy.addAdvice(0, failCertificateWrite);
        try {
            assertSame(rejection, assertThrows(RuntimeException.class,
                    () -> partyService.updateParties(parties, new HashMap<>())));
        } finally {
            proxy.removeAdvice(failCertificateWrite);
        }
        assertTrue(reached.get());
        assertEquals(TransactionSynchronization.STATUS_ROLLED_BACK, certificateCompletion.get());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertNotEquals(originalVersion, pModeProvider.getCurrentPmode().getId());
        assertEquals("http://saved.example/msh", configurationDAO.readEager().getParty().getEndpoint());
        assertEquals("http://saved.example/msh", pModeProvider.getGatewayParty().getEndpoint());
        // Retry without the injected failure must remain usable.
        assertDoesNotThrow(() -> partyService.updateParties(parties, new HashMap<>()));
    }

    private <T> Future<T> submitPoolWorker(ExecutorService executor, Domain domain, Authentication auth, Callable<T> operation) {
        return executor.submit(() -> {
            domainContextProvider.setCurrentDomain(domain);
            SecurityContextHolder.getContext().setAuthentication(auth);
            try {
                return operation.call();
            } finally {
                SecurityContextHolder.clearContext();
                domainContextProvider.clearCurrentDomain();
            }
        });
    }

    private long prepareArchivedPMode() {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertTrue(dynamicPartyDao.findDynamicParties().isEmpty(), "Restore concurrency fixture must be exclusively static");
        // Persist both versions through the application service, never by fabricating an archive through a DAO.
        pModeService.updatePModeFile(pmode, "EDELIVERY-17629 archived static version");
        final long archivedId = pModeProvider.getCurrentPmode().getId();
        pModeService.updatePModeFile(changedGatewayEndpoint(), "EDELIVERY-17629 newer static version");
        assertNotEquals(archivedId, pModeProvider.getCurrentPmode().getId());
        assertEquals("http://changed.example/msh", pModeProvider.getGatewayParty().getEndpoint());
        assertNotEquals(configurationEndpoint(pmode), pModeProvider.getGatewayParty().getEndpoint());
        return archivedId;
    }

    private List<ValidationIssue> restoreArchivedPMode(long archivedId) {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Real Restore entry must not inherit a test transaction");
        final List<ValidationIssue> issues = pModeResource.restorePmode(archivedId).getIssues();
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Restore must finish its transaction before returning");
        return issues;
    }

    private String configurationEndpoint(byte[] content) {
        final Configuration configuration = pModeProvider.getPModeConfiguration(content);
        final String gatewayName = pModeProvider.getGatewayParty().getName();
        return configuration.getBusinessProcesses().getPartiesXml().getParty().stream()
                .filter(party -> gatewayName.equals(party.getName())).findFirst().orElseThrow().getEndpoint();
    }

    private byte[] changedGatewayEndpoint() {
        final Configuration configuration = pModeProvider.getPModeConfiguration(pmode);
        final String gatewayName = pModeProvider.getGatewayParty().getName();
        for (eu.domibus.common.model.configuration.Party party : configuration.getBusinessProcesses().getPartiesXml().getParty()) {
            if (gatewayName.equals(party.getName())) {
                party.setEndpoint("http://changed.example/msh");
                return pModeProvider.serializePModeConfiguration(configuration);
            }
        }
        throw new AssertionError("Gateway party missing from the baseline XML");
    }

    private List<ValidationIssue> upload(byte[] content, boolean serviceUpload) {
        if (serviceUpload) {
            return pModeService.updatePModeFile(content, "EDELIVERY-17629 service upload");
        }
        return pModeProvider.updatePModes(content, "EDELIVERY-17629 direct upload");
    }

    private void assertConfigurationCachesInvalidated() {
        final Object provider = AopTestUtils.getUltimateTargetObject(((MultiDomainPModeProvider) pModeProvider).getCurrentPModeProvider());
        assertNull(ReflectionTestUtils.getField(provider, "configuration"));
        assertNull(ReflectionTestUtils.getField(provider, "dynamicInitiatorProcesses"));
        assertNull(ReflectionTestUtils.getField(provider, "dynamicResponderProcesses"));
        assertTrue(((Map<?, ?>) ReflectionTestUtils.getField(provider, "pullProcessByMpcCache")).isEmpty());
        assertTrue(((Map<?, ?>) ReflectionTestUtils.getField(provider, "pullProcessesByInitiatorCache")).isEmpty());
    }

    private void joinAndLogFailure(CompletableFuture<?> operation, String description) throws Exception {
        if (operation != null) {
            operation.handle((result, failure) -> {
                if (failure != null) {
                    LOG.info("Concurrent [{}] failed during the PMode lock-order reproduction", description, failure);
                }
                return null;
            }).get(60, TimeUnit.SECONDS);
        }
    }

    /** Uses the same domain/authentication propagation as the concurrent discovery/Parties Save ITs. */
    private <T> CompletableFuture<T> submitOperation(Callable<T> operation) {
        final Domain domain = domainContextProvider.getCurrentDomain();
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return CompletableFuture.supplyAsync(() -> domainTaskExecutor.submitCallable(
                operation, domain, authentication, ExecutorWaitPolicy.WAIT, 60L, TimeUnit.SECONDS, null));
    }

    /**
     * DAO advice follows DynamicDiscoveryLookupServiceTestIT's interception precedent. Row wait inspection
     * follows DynamicDiscoveryServiceTestIT.DiscoveryPartyRowLockProbe; no persistence result is mocked.
     */
    private class PModeWriteProbe implements AutoCloseable {
        private final CountDownLatch uploadFlushed = new CountDownLatch(1);
        private final CountDownLatch saveEntered = new CountDownLatch(1);
        private final CountDownLatch resumeUpload = new CountDownLatch(1);
        private final CountDownLatch resumeSave = new CountDownLatch(1);
        private final AtomicReference<Thread> uploadThread = new AtomicReference<>();
        private final AtomicReference<Thread> saveThread = new AtomicReference<>();
        private final AtomicReference<Integer> uploadSession = new AtomicReference<>();
        private final AtomicReference<Integer> saveSession = new AtomicReference<>();
        private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        private final Object configurationLock = ConfigurationLockContainer.getForDomain(domainContextProvider.getCurrentDomain());
        private final Advised configurationProxy = (Advised) configurationDAO;
        private final Advised partyProxy = (Advised) dynamicPartyDao;
        private final MethodInterceptor configurationAdvice = this::observeConfigurationWrite;
        private final MethodInterceptor partyAdvice = this::observePartyRead;
        private final boolean saveFirst;
        private final Callable<List<ValidationIssue>> writer;
        private final String restoredEndpoint;
        private final AtomicBoolean restorationCommitted = new AtomicBoolean();

        private PModeWriteProbe(boolean saveFirst, Callable<List<ValidationIssue>> writer, String restoredEndpoint) {
            this.saveFirst = saveFirst;
            this.writer = writer;
            this.restoredEndpoint = restoredEndpoint;
            configurationProxy.addAdvice(0, configurationAdvice);
            partyProxy.addAdvice(0, partyAdvice);
        }

        private CompletableFuture<List<ValidationIssue>> submitUpload() {
            return submitOperation(() -> {
                uploadThread.set(Thread.currentThread());
                return writer.call();
            });
        }

        private CompletableFuture<List<ValidationIssue>> submitSave(List<Party> parties) {
            return submitOperation(() -> {
                saveThread.set(Thread.currentThread());
                return partyService.updateParties(parties, new HashMap<>());
            });
        }

        private Object observePartyRead(MethodInvocation invocation) throws Throwable {
            if (Thread.currentThread() == uploadThread.get() && "findDynamicParties".equals(invocation.getMethod().getName())) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Upload must start its transaction before reading dynamic parties");
                assertTrue(Thread.holdsLock(configurationLock), "Upload must hold the monitor before reading dynamic parties");
            }
            if (Thread.currentThread() == saveThread.get() && "findDynamicPartyNames".equals(invocation.getMethod().getName())) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(Thread.holdsLock(configurationLock), "Parties Save must hold the real domain monitor before its first DAO read");
                saveSession.set(jdbc.queryForObject("SELECT SESSION_ID()", Integer.class));
                saveEntered.countDown();
                if (saveFirst) {
                    assertTrue(resumeSave.await(15, TimeUnit.SECONDS), "Resume Save after Upload reaches the monitor");
                }
            }
            return invocation.proceed();
        }

        private Object observeConfigurationWrite(MethodInvocation invocation) throws Throwable {
            final Thread worker = Thread.currentThread();
            if (worker != uploadThread.get() && worker != saveThread.get()) {
                return invocation.proceed();
            }
            if ("updateConfiguration".equals(invocation.getMethod().getName())) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                if (worker == uploadThread.get()) {
                    uploadSession.set(jdbc.queryForObject("SELECT SESSION_ID()", Integer.class));
                }
                final Integer originalTimeout = jdbc.queryForObject("CALL LOCK_TIMEOUT()", Integer.class);
                // H2 can wait once per failed batch entry; the worker deadline must also cover the full batch rollback.
                jdbc.execute("SET LOCK_TIMEOUT 3000");
                try {
                    return invocation.proceed();
                } finally {
                    jdbc.execute("SET LOCK_TIMEOUT " + originalTimeout);
                }
            }
            final Object result = invocation.proceed();
            if (worker == uploadThread.get() && "flush".equals(invocation.getMethod().getName())) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                if (restoredEndpoint != null) {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                            assertTrue(Thread.holdsLock(configurationLock));
                            assertEquals(restoredEndpoint, pModeProvider.getGatewayParty().getEndpoint());
                            assertEquals(restoredEndpoint, configurationDAO.readEager().getParty().getEndpoint());
                            assertArrayEquals(pmode, pModeService.getPModeFile(pModeProvider.getCurrentPmode().getId()));
                        }

                        @Override
                        public void afterCompletion(int status) {
                            assertTrue(Thread.holdsLock(configurationLock));
                            restorationCommitted.set(status == STATUS_COMMITTED);
                        }
                    });
                }
                uploadFlushed.countDown();
                assertTrue(resumeUpload.await(15, TimeUnit.SECONDS), "Resume Upload after the competing Save has started");
            }
            return result;
        }

        private boolean saveWaitsOnUploadRows() {
            if (saveSession.get() == null || uploadSession.get() == null) {
                return false;
            }
            return jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.SESSIONS "
                            + "WHERE SESSION_ID = ? AND BLOCKER_ID = ? AND UPPER(EXECUTING_STATEMENT) LIKE '%TB_PM_%'",
                    Integer.class, saveSession.get(), uploadSession.get()) == 1;
        }

        private boolean uploadWaitsOnSaveMonitor() {
            return waitsOnMonitor(uploadThread.get(), saveThread.get());
        }

        private boolean saveWaitsOnUploadMonitor() {
            return waitsOnMonitor(saveThread.get(), uploadThread.get());
        }

        private boolean waitsOnMonitor(Thread waiter, Thread owner) {
            if (waiter == null || owner == null) {
                return false;
            }
            final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(waiter.getId());
            return info != null && info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null
                    && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(configurationLock)
                    && info.getLockOwnerId() == owner.getId();
        }

        private boolean hasLockCycle() {
            return uploadWaitsOnSaveMonitor() && saveWaitsOnUploadRows();
        }

        private void logLockCycle(boolean saveFirst) {
            LOG.info("EDELIVERY-17629 confirmed lock cycle; saveFirst [{}], upload session [{}], save session [{}], blocked SQL [{}]",
                    saveFirst, uploadSession.get(), saveSession.get(),
                    jdbc.queryForObject("SELECT EXECUTING_STATEMENT FROM INFORMATION_SCHEMA.SESSIONS WHERE SESSION_ID = ?",
                            String.class, saveSession.get()));
            LOG.info("Upload monitor wait: [{}]", ManagementFactory.getThreadMXBean().getThreadInfo(uploadThread.get().getId(), 40));
            LOG.info("Parties Save SQL wait: [{}]", ManagementFactory.getThreadMXBean().getThreadInfo(saveThread.get().getId(), 40));
        }

        @Override
        public void close() {
            resumeUpload.countDown();
            resumeSave.countDown();
            configurationProxy.removeAdvice(configurationAdvice);
            partyProxy.removeAdvice(partyAdvice);
        }
    }
}
