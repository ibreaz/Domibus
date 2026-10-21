package eu.domibus.core.jms.recovery;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.jms.spi.InternalJmsMessage;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.jms.TextMessage;
import jakarta.jms.TransactionRolledBackException;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies shutdown boundaries through the shared Spring services, database transactions and broker.
 * Only the one-way shutdown state is isolated so that the shared application remains usable afterwards.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryShutdownIT extends AbstractJmsRecoveryIT {

    @Autowired
    private Environment environment;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private DomibusShutdownService domibusShutdownService;

    private DomibusShutdownService originalProcessorDomibusShutdownService;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private Queue queue;

    private String queueName;

    private final List<Advisor> persistenceAdvisors = new ArrayList<>();

    @BeforeEach
    void prepareShutdownScenario() throws Exception {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_DELAY, "5");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_DELAY, "5");
        queueName = "domibus.jms.recovery.shutdown.it." + UUID.randomUUID();
        queue = createRecoveryQueue(queueName);
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
        domibusShutdownService = new DomibusShutdownService(environment);
        originalProcessorDomibusShutdownService = replaceShutdownService(jmsRecoveryBatchProcessor, domibusShutdownService);
    }

    @AfterEach
    void restoreSharedServices() {
        removePersistenceObservers();
        if (originalProcessorDomibusShutdownService != null) {
            replaceShutdownService(jmsRecoveryBatchProcessor, originalProcessorDomibusShutdownService);
        }
        if (jmsRecoveryBrokerFaults != null) {
            jmsRecoveryBrokerFaults.close();
            while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                // Drain only this test's queue; no application listener consumes its messages.
            }
        }
    }

    @Test
    void persistsRecoveryAndRunsPostCommitHandlerWhenShutdownStartsAfterDatabaseCommit() {
        long businessOutcomeId = createBusinessOutcome();
        AtomicBoolean persisted = new AtomicBoolean();
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            domibusShutdownService.beginShutdown();
            JmsRecoveryBatch committedBatch = readCommittedBatch(businessOutcomeId);
            assertEquals("COMMITTED", committedBatch.getMessageId());
            assertShutdownRequested();
            throw new TransactionRolledBackException("Injected broker failure after the database commit");
        });
        observePersistence("saveRecoveryBatch", invocation -> {
            assertShutdownRequested();
            long recoveryBatchId = (Long) invocation.proceed();
            JmsRecoveryBatch recoveryBatch = readRecoveryBatch(recoveryBatchId);
            assertNotNull(recoveryBatch, "Recovery persistence must have committed");
            assertShutdownRequested();
            persisted.set(true);
            return recoveryBatchId;
        });

        jmsRecoveryService.executeWithJmsRecovery("accepted-message", () -> recordBusinessOutcome(businessOutcomeId), failure -> {
            assertTrue(persisted.get());
            assertShutdownRequested();
        });

        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
        List<Long> pendingBatchIds = pendingBatchIds();
        assertEquals(1, pendingBatchIds.size());
        Message queuedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        assertNull(queuedMessage);
    }

    @Test
    void persistenceFailureReachesFailureHandlerAfterShutdownStarts() {
        long businessOutcomeId = createBusinessOutcome();
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            domibusShutdownService.beginShutdown();
            throw new TransactionRolledBackException("Injected broker failure after the database commit");
        });
        observePersistence("saveRecoveryBatch", invocation -> {
            assertShutdownRequested();
            return invocation.proceed();
        });
        AtomicBoolean handled = new AtomicBoolean();

        // A real database constraint fails the recovery INSERT after the business transaction committed.
        jmsRecoveryService.executeWithJmsRecovery("x".repeat(300), () -> recordBusinessOutcome(businessOutcomeId), failure -> {
            assertShutdownRequested();
            assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
            assertEquals(1, failure.getCause().getSuppressed().length);
            assertInstanceOf(DataIntegrityViolationException.class, failure.getCause().getSuppressed()[0]);
            handled.set(true);
        });

        assertTrue(handled.get());
        JmsRecoveryBatch businessOutcome = readRecoveryBatch(businessOutcomeId);
        assertEquals("COMMITTED", businessOutcome.getMessageId());
        List<Long> pendingBatchIds = pendingBatchIds();
        assertTrue(pendingBatchIds.isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void acceptedTransactionCanCommitDuringShutdownWithRecoveryDisabled() {
        long businessOutcomeId = createBusinessOutcome();
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        domibusShutdownService.beginShutdown();
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertShutdownRequested();
            assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
        });

        jmsRecoveryService.executeWithJmsRecovery("accepted-message", () -> recordBusinessOutcome(businessOutcomeId));

        JmsRecoveryBatch businessOutcome = readRecoveryBatch(businessOutcomeId);
        assertEquals("COMMITTED", businessOutcome.getMessageId());
        List<Long> pendingBatchIds = pendingBatchIds();
        assertTrue(pendingBatchIds.isEmpty());
        Message queuedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(queuedMessage);
    }

    @Test
    void databaseRollbackPreservesOriginalFailureDuringShutdown() {
        long businessOutcomeId = createBusinessOutcome();
        DomibusCoreException businessFailure = new DomibusCoreException("Business action rolled back");

        DomibusCoreException thrown = assertThrows(DomibusCoreException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("accepted-message", () -> {
                    TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
                    transactionTemplate.executeWithoutResult(status -> {
                        jmsRecoveryCapture.bindToCurrentTransaction();
                        JmsRecoveryBatch businessOutcome = em.find(JmsRecoveryBatch.class, businessOutcomeId);
                        businessOutcome.setMessageId("UNCOMMITTED");
                        JmsMessage jmsMessage = new JmsMessage();
                        jmsManager.sendMessageToQueue(jmsMessage, queue);
                        domibusShutdownService.beginShutdown();
                        assertShutdownRequested();
                        throw businessFailure;
                    });
                }));
        assertSame(businessFailure, thrown);

        JmsRecoveryBatch businessOutcome = readRecoveryBatch(businessOutcomeId);
        assertEquals("ORIGINAL", businessOutcome.getMessageId());
        List<Long> pendingBatchIds = pendingBatchIds();
        assertTrue(pendingBatchIds.isEmpty());
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        Message queuedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        assertNull(queuedMessage);
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void doesNotTouchDatabaseOrBrokerWhenShutdownHasStarted() {
        long recoveryBatchId = createPendingBatch("pending");
        domibusShutdownService.beginShutdown();
        observePersistence(null, invocation -> {
            fail("A stopped recovery scan must not invoke persistence: " + invocation.getMethod().getName());
            return null;
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        removePersistenceObservers();
        JmsRecoveryBatch recoveryBatch = readRecoveryBatch(recoveryBatchId);
        assertEquals(0, recoveryBatch.getAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
    }

    @Test
    void finishesPublishedBatchDeletionBeforeStoppingScan() throws JMSException {
        long firstBatchId = createPendingBatch("accepted");
        long secondBatchId = createPendingBatch("pending");
        makeFirstDue(firstBatchId);
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            domibusShutdownService.beginShutdown();
            assertShutdownRequested();
            JmsRecoveryBatch firstBatch = readRecoveryBatch(firstBatchId);
            assertNotNull(firstBatch);
        });
        AtomicBoolean deleted = new AtomicBoolean();
        observePersistence("deleteRecoveredBatch", invocation -> {
            assertShutdownRequested();
            Object result = invocation.proceed();
            JmsRecoveryBatch firstBatch = readRecoveryBatch(firstBatchId);
            assertNull(firstBatch, "Deletion must have committed before the recovery scan stops");
            assertShutdownRequested();
            deleted.set(true);
            return result;
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertTrue(deleted.get());
        JmsRecoveryBatch secondBatch = readRecoveryBatch(secondBatchId);
        assertEquals(0, secondBatch.getAttempts());
        Message publishedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        TextMessage textMessage = assertInstanceOf(TextMessage.class, publishedMessage);
        String content = textMessage.getText();
        assertEquals("accepted", content);
        Message queuedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        assertNull(queuedMessage);
    }

    @Test
    void finishesFailedBatchBackoffBeforeStoppingScan() {
        long firstBatchId = createPendingBatch("accepted");
        long secondBatchId = createPendingBatch("pending");
        makeFirstDue(firstBatchId);
        long beforeAttempt = System.currentTimeMillis();
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            domibusShutdownService.beginShutdown();
            throw new TransactionRolledBackException("Injected broker failure during shutdown");
        });
        AtomicBoolean backoffCommitted = new AtomicBoolean();
        observePersistence("scheduleNextRecoveryAttempt", invocation -> {
            assertShutdownRequested();
            Object result = invocation.proceed();
            JmsRecoveryBatch batch = readRecoveryBatch(firstBatchId);
            assertTrue(batch.getNextAttempt().getTime() >= beforeAttempt + 5000L);
            assertEquals(SynchedLocalTransactionFailedException.class.getName(), batch.getLastError());
            assertShutdownRequested();
            backoffCommitted.set(true);
            return result;
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertTrue(backoffCommitted.get());
        JmsRecoveryBatch firstBatch = readRecoveryBatch(firstBatchId);
        assertEquals(1, firstBatch.getAttempts());
        JmsRecoveryBatch secondBatch = readRecoveryBatch(secondBatchId);
        assertEquals(0, secondBatch.getAttempts());
        Message queuedMessage = jmsRecoveryBrokerFaults.receive(queueName);
        assertNull(queuedMessage);
    }

    @Test
    void finishesMaintenanceWithoutStartingReplayWhenShutdownBeginsDuringScan() {
        long recoveryBatchId = createPendingBatch("pending");
        makeFirstDue(recoveryBatchId);
        AtomicBoolean maintenanceCompleted = new AtomicBoolean();
        observePersistence("findAndMarkExpiredBatches", invocation -> {
            Object result = invocation.proceed();
            domibusShutdownService.beginShutdown();
            assertShutdownRequested();
            return result;
        });
        observePersistence("findDueBatchIds", invocation -> {
            assertShutdownRequested();
            Object result = invocation.proceed();
            maintenanceCompleted.set(true);
            return result;
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertTrue(maintenanceCompleted.get());
        JmsRecoveryBatch recoveryBatch = readRecoveryBatch(recoveryBatchId);
        assertEquals(0, recoveryBatch.getAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
    }

    private long createBusinessOutcome() {
        long businessOutcomeId = jmsRecoveryPersistenceService.saveRecoveryBatch("ORIGINAL", List.of());
        inRecoveryTransaction(() -> {
            JmsRecoveryBatch businessOutcome = em.find(JmsRecoveryBatch.class, businessOutcomeId);
            businessOutcome.setExhausted(true);
            return null;
        });
        return businessOutcomeId;
    }

    private JmsRecoveryBatch readCommittedBatch(long recoveryBatchId) {
        // JMS commit runs after the database commit while Spring may still bind the old persistence context.
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactionTemplate.execute(status -> jmsRecoveryBatchDao.read(recoveryBatchId));
    }

    private void recordBusinessOutcome(long businessOutcomeId) {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.executeWithoutResult(status -> {
            jmsRecoveryCapture.bindToCurrentTransaction();
            JmsRecoveryBatch businessOutcome = em.find(JmsRecoveryBatch.class, businessOutcomeId);
            businessOutcome.setMessageId("COMMITTED");
            JmsMessage jmsMessage = new JmsMessage();
            jmsMessage.setContent("accepted notification");
            jmsManager.sendMessageToQueue(jmsMessage, queue);
        });
    }

    private long createPendingBatch(String messageId) {
        InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        internalJmsMessage.setContent(messageId);
        JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(internalJmsMessage, queueName, null);
        List<JmsMessageSnapshot> snapshots = List.of(snapshot);
        return jmsRecoveryPersistenceService.saveRecoveryBatch(messageId, snapshots);
    }

    private void makeFirstDue(long recoveryBatchId) {
        inRecoveryTransaction(() -> {
            JmsRecoveryBatch recoveryBatch = em.find(JmsRecoveryBatch.class, recoveryBatchId);
            Date nextAttempt = new Date(System.currentTimeMillis() - 1000L);
            recoveryBatch.setNextAttempt(nextAttempt);
            return null;
        });
    }

    private List<Long> pendingBatchIds() {
        Date now = new Date();
        Date expiryCutoff = new Date(0);
        return jmsRecoveryPersistenceService.findDueBatchIds(now, expiryCutoff, 100);
    }

    private void assertShutdownRequested() {
        assertTrue(domibusShutdownService.isStopping());
    }

    private void observePersistence(String methodName, MethodInterceptor methodInterceptor) {
        Thread testThread = Thread.currentThread();
        Advisor advisor = new DefaultPointcutAdvisor((MethodInterceptor) invocation -> {
            if (Thread.currentThread() == testThread && (methodName == null || methodName.equals(invocation.getMethod().getName()))) {
                return methodInterceptor.invoke(invocation);
            }
            return invocation.proceed();
        });
        Advised advised = assertInstanceOf(Advised.class, jmsRecoveryPersistenceService);
        advised.addAdvisor(0, advisor);
        persistenceAdvisors.add(advisor);
    }

    private void removePersistenceObservers() {
        Advised advised = assertInstanceOf(Advised.class, jmsRecoveryPersistenceService);
        for (Advisor advisor : persistenceAdvisors) {
            boolean removed = advised.removeAdvisor(advisor);
            assertTrue(removed);
        }
        persistenceAdvisors.clear();
    }

    private DomibusShutdownService replaceShutdownService(Object service, DomibusShutdownService replacement) {
        Object target = AopTestUtils.getUltimateTargetObject(service);
        DomibusShutdownService previous = (DomibusShutdownService) ReflectionTestUtils.getField(target, "domibusShutdownService");
        ReflectionTestUtils.setField(target, "domibusShutdownService", replacement);
        return previous;
    }
}
