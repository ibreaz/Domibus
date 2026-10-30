package eu.domibus.core.pmode.provider;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.party.Party;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryDeletePmodePartiesCommandTask;
import eu.domibus.web.rest.PModeResource;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DEPLOYMENT_CLUSTERED;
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
