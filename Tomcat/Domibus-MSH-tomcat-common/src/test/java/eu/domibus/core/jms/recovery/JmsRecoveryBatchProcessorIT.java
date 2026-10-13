package eu.domibus.core.jms.recovery;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.jms.spi.InternalJmsMessage;
import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.TextMessage;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the injected processor, transactional publisher and persistence against the shared database and broker.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryBatchProcessorIT extends AbstractJmsRecoveryIT {

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private String queueName;

    private final List<Advisor> persistenceFaultAdvisors = new ArrayList<>();

    @BeforeEach
    void prepareReplayScenario() throws Exception {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_BATCH_SIZE, "100");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_DELAY, "5");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_DELAY, "5");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE, "21600");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ALERT_SECONDS, "900");
        queueName = "domibus.jms.recovery.processor.it." + UUID.randomUUID();
        createRecoveryQueue(queueName);
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
    }

    @AfterEach
    void restoreProviderAndPersistenceAdvice() {
        try {
            removePersistenceFaults();
        } finally {
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
                while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                    // Drain only this test's isolated queue.
                }
            }
        }
    }

    @Test
    void publishesInOrderAndDeletesTheBatchOnlyAfterJmsCommit() throws JMSException {
        long id = createBatch("ordered");
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            // Spring unbinds the resource before committing the synchronized JMS session in afterCommit.
            assertFalse(TransactionSynchronizationManager.hasResource(jmsRecoveryBrokerFaults.getConnectionFactory()));
            JmsRecoveryBatch batch = inNewTransaction(() -> em.find(JmsRecoveryBatch.class, id));
            assertNotNull(batch, "The recovery row must still exist when the JMS commit starts");
            assertEquals(1, batch.getAttempts(), "The attempt was committed before publication");
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(readRecoveryBatch(id));
        assertDeliveredBatch("ordered");
        assertFalse(TransactionSynchronizationManager.hasResource(jmsRecoveryBrokerFaults.getConnectionFactory()));
    }

    @Test
    void failedCommitRetainsTheBatchForSuccessfulRetry() throws JMSException {
        long id = createBatch("commit-failure");
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { throw new JMSException("Injected commit failure"); });
        long beforeAttempt = System.currentTimeMillis();

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch batch = readRecoveryBatch(id);
        assertNotNull(batch);
        assertEquals(1, batch.getAttempts());
        assertEquals(SynchedLocalTransactionFailedException.class.getName(), batch.getLastError());
        assertTrue(batch.getNextAttempt().getTime() >= beforeAttempt + 5000L);
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(TransactionSynchronizationManager.hasResource(jmsRecoveryBrokerFaults.getConnectionFactory()));

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        makeDue(id);
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(id));
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("commit-failure");
    }

    @Test
    void secondSendFailureRollsBackAllJmsMessagesAndRetainsTheBatch() {
        long id = createBatch("send-failure");
        jmsRecoveryBrokerFaults.setBeforeSend(() -> {
            if (jmsRecoveryBrokerFaults.getSendAttempts() == 2) {
                throw new JMSException("Injected failure on second send");
            }
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch batch = readRecoveryBatch(id);
        assertNotNull(batch);
        assertEquals(1, batch.getAttempts());
        assertNotNull(batch.getLastError());
        assertEquals(2, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(TransactionSynchronizationManager.hasResource(jmsRecoveryBrokerFaults.getConnectionFactory()));
    }

    @Test
    void deletionFailureRetainsCommittedMessagesForAtLeastOnceReplay() throws JMSException {
        long id = createBatch("delete-failure");
        failPersistenceCall("deleteRecoveredBatch", id, new DomibusCoreException("Injected recovery deletion failure"));

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch batch = readRecoveryBatch(id);
        assertNotNull(batch);
        assertEquals(1, batch.getAttempts());
        assertEquals(DomibusCoreException.class.getName(), batch.getLastError());
        assertDeliveredBatch("delete-failure");

        removePersistenceFaults();
        makeDue(id);
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(id));
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("delete-failure");
    }

    @Test
    void expiredBatchesAreMarkedBeforeOverdueDiagnosticsAndPublication() {
        long expired = createBatch("expired");
        long overdue = createBatch("overdue");
        setCreationTime(expired, new Date(System.currentTimeMillis() - 21601000L));
        setCreationTime(overdue, new Date(System.currentTimeMillis() - 901000L));
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> inNewTransaction(() -> {
            JmsRecoveryBatch expiredBatch = em.find(JmsRecoveryBatch.class, expired);
            assertTrue(expiredBatch.isExhausted());
            assertEquals(0, expiredBatch.getAttempts());
            assertNull(expiredBatch.getLastAlert());
            assertNotNull(em.find(JmsRecoveryBatch.class, overdue).getLastAlert());
            return null;
        }));

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertTrue(readRecoveryBatch(expired).isExhausted());
        assertEquals(0, readRecoveryBatch(expired).getAttempts());
        assertNull(readRecoveryBatch(overdue));
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
    }

    @Test
    void disablingRecoveryRetainsPendingAndExpiredBatchesUntilReenabled() throws JMSException {
        long expired = createBatch("expired-disabled");
        long overdue = createBatch("overdue-disabled");
        setCreationTime(expired, new Date(System.currentTimeMillis() - 21601000L));
        setCreationTime(overdue, new Date(System.currentTimeMillis() - 901000L));
        Date expiredNextAttempt = readRecoveryBatch(expired).getNextAttempt();
        Date overdueNextAttempt = readRecoveryBatch(overdue).getNextAttempt();
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        for (long id : new long[]{expired, overdue}) {
            JmsRecoveryBatch batch = readRecoveryBatch(id);
            assertNotNull(batch);
            assertFalse(batch.isExhausted());
            assertEquals(0, batch.getAttempts());
            assertNull(batch.getLastAlert());
            assertNull(batch.getLastError());
        }
        assertEquals(expiredNextAttempt, readRecoveryBatch(expired).getNextAttempt());
        assertEquals(overdueNextAttempt, readRecoveryBatch(overdue).getNextAttempt());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());

        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch expiredBatch = readRecoveryBatch(expired);
        assertTrue(expiredBatch.isExhausted());
        assertEquals(0, expiredBatch.getAttempts());
        assertNull(expiredBatch.getLastAlert());
        assertNull(readRecoveryBatch(overdue));
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("overdue-disabled");
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
    }

    @Test
    void disablingRecoveryDuringPublicationFinishesTheCurrentBatchAndLeavesTheNextPending() throws JMSException {
        long first = createBatch("current-batch");
        long second = createBatch("next-batch");
        makeDue(first);
        jmsRecoveryBrokerFaults.setBeforeSend(() -> {
            if (jmsRecoveryBrokerFaults.getSendAttempts() == 1) {
                setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
            }
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(first));
        assertEquals(0, readRecoveryBatch(second).getAttempts());
        assertEquals(2, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("current-batch");
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));

        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(second));
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("next-batch");
    }

    @Test
    void malformedStoredBatchIsRetainedWithoutBlockingTheNextBatch() throws JMSException {
        long malformedId = createBatch("malformed");
        long validId = createBatch("valid");
        makeDue(malformedId);
        inRecoveryTransaction(() -> {
            em.find(JmsRecoveryBatch.class, malformedId).setSnapshots("{\"snapshots\":[");
            return null;
        });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch malformedBatch = readRecoveryBatch(malformedId);
        assertNotNull(malformedBatch);
        assertEquals(1, malformedBatch.getAttempts());
        assertEquals("{\"snapshots\":[", malformedBatch.getSnapshots());
        assertEquals(DomibusJMSException.class.getName(), malformedBatch.getLastError());
        assertNull(readRecoveryBatch(validId));
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertDeliveredBatch("valid");
    }

    private long createBatch(String messageId) {
        InternalJmsMessage status = new InternalJmsMessage();
        status.setContent(messageId + "-status");
        InternalJmsMessage success = new InternalJmsMessage();
        success.setMessageType(InternalJmsMessage.MessageType.MAP_MESSAGE);
        success.setType("MESSAGE_SEND_SUCCESS");
        success.setJmsCorrelationId(messageId);
        success.setProperty("BODY", messageId + "-notification");
        return jmsRecoveryPersistenceService.saveRecoveryBatch(messageId, List.of(
                JmsMessageSnapshot.snapshot(status, queueName, null), JmsMessageSnapshot.snapshot(success, queueName, null)));
    }

    private void assertDeliveredBatch(String messageId) throws JMSException {
        TextMessage status = assertInstanceOf(TextMessage.class, jmsRecoveryBrokerFaults.receive(queueName));
        assertEquals(messageId + "-status", status.getText());
        MapMessage success = assertInstanceOf(MapMessage.class, jmsRecoveryBrokerFaults.receive(queueName));
        assertEquals("MESSAGE_SEND_SUCCESS", success.getJMSType());
        assertEquals(messageId, success.getJMSCorrelationID());
        assertEquals(messageId + "-notification", success.getStringProperty("BODY"));
    }

    private void makeDue(long id) {
        inRecoveryTransaction(() -> {
            em.find(JmsRecoveryBatch.class, id).setNextAttempt(new Date(System.currentTimeMillis() - 1000L));
            return null;
        });
    }

    private void setCreationTime(long id, Date creationTime) {
        inRecoveryTransaction(() -> em.createNativeQuery("update TB_JMS_RECOVERY set CREATION_TIME = :created where ID_PK = :id")
                .setParameter("created", creationTime).setParameter("id", id).executeUpdate());
    }

    private <T> T inNewTransaction(Supplier<T> action) {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactionTemplate.execute(status -> action.get());
    }

    private void failPersistenceCall(String methodName, long batchId, RuntimeException failure) {
        Thread testThread = Thread.currentThread();
        MethodInterceptor interceptor = invocation -> {
            if (Thread.currentThread() == testThread && methodName.equals(invocation.getMethod().getName())) {
                Object argument = invocation.getArguments()[0];
                long invokedBatchId = argument instanceof JmsRecoveryBatch batch ? batch.getEntityId() : (Long) argument;
                if (invokedBatchId == batchId) {
                    throw failure;
                }
            }
            return invocation.proceed();
        };
        Advisor advisor = new DefaultPointcutAdvisor(interceptor);
        assertInstanceOf(Advised.class, jmsRecoveryPersistenceService).addAdvisor(0, advisor);
        persistenceFaultAdvisors.add(advisor);
    }

    private void removePersistenceFaults() {
        Advised advised = assertInstanceOf(Advised.class, jmsRecoveryPersistenceService);
        for (Advisor advisor : persistenceFaultAdvisors) {
            assertTrue(advised.removeAdvisor(advisor));
        }
        persistenceFaultAdvisors.clear();
    }
}
