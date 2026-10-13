package eu.domibus.core.jms.recovery;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.messaging.MessageConstants;
import jakarta.jms.JMSException;
import jakarta.jms.Queue;
import jakarta.jms.TransactionRolledBackException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jms.JmsException;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Uses the shared application services, domain database and embedded broker. An exhausted recovery
 * row represents an independent business outcome; these tests do not simulate a full AS4 exchange.
 * TransactionTemplate drives the real application's transaction manager around that test action.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryTransactionIT extends AbstractJmsRecoveryIT {

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    private InternalJMSManager internalJmsManager;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private Queue queue;

    private String queueName;

    private long businessOutcomeId;

    @BeforeEach
    void prepareTransactionScenario() throws Exception {
        queueName = "domibus.jms.recovery.transaction.it." + UUID.randomUUID();
        queue = createRecoveryQueue(queueName);
        businessOutcomeId = jmsRecoveryPersistenceService.saveRecoveryBatch("SEND_ENQUEUED", List.of());
        inRecoveryTransaction(() -> {
            JmsRecoveryBatch batch = em.find(JmsRecoveryBatch.class, businessOutcomeId);
            batch.setExhausted(true);
            batch.setAttempts(1);
            return null;
        });
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            throw new TransactionRolledBackException("Injected broker failure at local JMS commit");
        });
    }

    @AfterEach
    void restoreJmsProvider() {
        if (jmsRecoveryBrokerFaults != null) {
            jmsRecoveryBrokerFaults.close();
            while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                // Drain the isolated test queue; no application listener consumes its messages.
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = InternalJmsMessage.MessageType.class, names = {"TEXT_MESSAGE", "MAP_MESSAGE"})
    void savesCompleteOrderedSnapshotsOnlyAfterBusinessDatabaseCommit(InternalJmsMessage.MessageType messageType) {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertEquals("ACKNOWLEDGED", inNewTransaction(() -> em.find(JmsRecoveryBatch.class, businessOutcomeId).getMessageId()));
            throw new TransactionRolledBackException("Injected broker failover");
        });

        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("message@domibus.eu", () -> transaction(() -> {
                    updateBusinessOutcome("ACKNOWLEDGED");
                    JmsMessage message = new JmsMessage();
                    message.setContent("status-change");
                    send(message, messageType);
                    message.setContent("success");
                    message.setType("MESSAGE_SEND_SUCCESS");
                    message.setJmsCorrelationId("correlation");
                    message.setPriority(7);
                    message.setProperty("BODY", "serialized notification");
                    message.setProperty("EVENT_CLASS", "notification.class");
                    send(message, messageType);
                    message.getProperties().clear();
                    message.setContent("mutated after send");
                })));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        List<JmsRecoveryBatch> batches = recoveryBatches();
        assertEquals(1, batches.size());
        assertEquals("message@domibus.eu", batches.get(0).getMessageId());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batches.get(0));
        assertEquals(2, snapshots.size());
        assertEquals("status-change", snapshots.get(0).content());
        assertEquals(messageType, snapshots.get(0).messageType());
        JmsMessageSnapshot success = snapshots.get(1);
        assertEquals(messageType, success.messageType());
        assertEquals("success", success.content());
        assertEquals("MESSAGE_SEND_SUCCESS", success.type());
        assertEquals("correlation", success.correlationId());
        assertEquals(7, success.priority());
        assertEquals(queueName, success.destination());
        assertNull(success.destinationBean());
        assertEquals(domainContextProvider.getCurrentDomain().getCode(), success.properties().get(MessageConstants.DOMAIN));
        assertEquals("serialized notification", success.properties().get("BODY"));
        assertEquals("notification.class", success.properties().get("EVENT_CLASS"));
        assertEquals(queueName, success.properties().get(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertThrows(UnsupportedOperationException.class, () -> success.properties().put("x", "y"));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void disabledRecoveryPropagatesTheOriginalCommitFailureWithoutCapturingMessages() {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        jmsRecoveryBrokerFaults.setBeforeSend(() -> assertFalse(jmsRecoveryCapture.isCaptureScopeOpen()));

        assertThrows(SynchedLocalTransactionFailedException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("disabled", () -> recordOutcome("ACKNOWLEDGED")));

        assertEquals("ACKNOWLEDGED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(recoveryBatches().isEmpty());
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void normalSuccessCommitsWithoutCreatingRecoveryRows() {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryService.executeWithJmsRecovery("message", () -> recordOutcome("ACKNOWLEDGED"));

        assertEquals("ACKNOWLEDGED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertNotNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void rolledBackBusinessTransactionNeverCreatesRecoveryRows() {
        assertThrows(DomibusCoreException.class, () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
            updateBusinessOutcome("ACKNOWLEDGED");
            send(new JmsMessage(), InternalJmsMessage.MessageType.TEXT_MESSAGE);
            throw new DomibusCoreException("Business action rolled back");
        })));

        assertRolledBackWithoutRecovery();
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
    }

    @Test
    void providerSendFailureRollsBackTheBusinessTransaction() {
        jmsRecoveryBrokerFaults.setBeforeSend(() -> { throw new JMSException("Injected send failure"); });
        assertThrows(JmsException.class, () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> recordOutcome("ACKNOWLEDGED")));

        assertRolledBackWithoutRecovery();
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
    }

    @Test
    void databaseConstraintFailureNeverCreatesRecoveryRows() {
        assertThrows(DataIntegrityViolationException.class, () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
            updateBusinessOutcome(null);
            send(new JmsMessage(), InternalJmsMessage.MessageType.TEXT_MESSAGE);
        })));

        assertRolledBackWithoutRecovery();
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
    }

    @Test
    void recoveryPersistenceFailurePreservesTheCommitFailureAndBusinessOutcome() {
        // The real recovery INSERT fails its MESSAGE_ID length constraint after the business transaction committed.
        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("x".repeat(300), () -> recordOutcome("ACKNOWLEDGED")));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        assertEquals(1, failure.getCause().getSuppressed().length);
        assertInstanceOf(DataIntegrityViolationException.class, failure.getCause().getSuppressed()[0]);
        assertEquals("ACKNOWLEDGED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void committedOutcomeIsProtectedWhenNoSnapshotsWereCaptured() {
        assertThrows(JmsPostCommitException.class, () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
            updateBusinessOutcome("WAITING_FOR_RETRY");
            // The internal manager deliberately bypasses the opt-in capture entry point.
            internalJmsManager.sendMessage(internalMessage("uncaptured"), queue, jmsTemplate);
        })));

        assertEquals("WAITING_FOR_RETRY", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void recognizedJmsExceptionBeforeDatabaseCommitIsNotMarkedAsCommitted() {
        SynchedLocalTransactionFailedException failure = new SynchedLocalTransactionFailedException("Injected premature failure", new JMSException("failover"));
        assertSame(failure, assertThrows(SynchedLocalTransactionFailedException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
                    updateBusinessOutcome("WAITING_FOR_RETRY");
                    send(new JmsMessage(), InternalJmsMessage.MessageType.TEXT_MESSAGE);
                    throw failure;
                }))));

        assertRolledBackWithoutRecovery();
    }

    @Test
    void committedOutcomeCallbackDoesNotHandleAnExceptionFromAnotherTransaction() {
        JmsPostCommitException downstreamFailure = new JmsPostCommitException(
                new SynchedLocalTransactionFailedException("Failure from a downstream transaction", new JMSException("failover")));
        AtomicBoolean callbackInvoked = new AtomicBoolean();

        JmsPostCommitException propagatedFailure = assertThrows(JmsPostCommitException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
                    updateBusinessOutcome("RECEIVED");
                    send(new JmsMessage(), InternalJmsMessage.MessageType.TEXT_MESSAGE);
                    throw downstreamFailure;
                }), failure -> callbackInvoked.set(true)));

        assertSame(downstreamFailure, propagatedFailure);
        assertFalse(callbackInvoked.get());
        assertRolledBackWithoutRecovery();
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
    }

    @Test
    void multipleTransactionBindingsCannotReuseEarlierCommitEvidence() {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            if (jmsRecoveryBrokerFaults.getCommitAttempts() == 2) {
                throw new TransactionRolledBackException("Second transaction failed at JMS commit");
            }
        });
        assertThrows(SynchedLocalTransactionFailedException.class, () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> {
            recordOutcome("WAITING_FOR_RETRY");
            recordOutcome("SEND_FAILURE");
        }));

        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void repeatedBindingToTheSameTransactionPreservesAllSnapshotsWithoutRegisteringAnotherSynchronization() {
        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
                    updateBusinessOutcome("SEND_FAILURE");
                    JmsMessage message = new JmsMessage();
                    message.setContent("failure");
                    send(message, InternalJmsMessage.MessageType.TEXT_MESSAGE);

                    List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
                    jmsRecoveryCapture.bindToCurrentTransaction();
                    assertEquals(synchronizations, TransactionSynchronizationManager.getSynchronizations());

                    message.setContent("status-change");
                    send(message, InternalJmsMessage.MessageType.TEXT_MESSAGE);
                })));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        assertEquals("SEND_FAILURE", readRecoveryBatch(businessOutcomeId).getMessageId());
        List<JmsRecoveryBatch> batches = recoveryBatches();
        assertEquals(1, batches.size());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batches.get(0));
        assertEquals(List.of("failure", "status-change"), snapshots.stream().map(JmsMessageSnapshot::content).toList());
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void bindingToRequiresNewDisablesRecoveryForBothInnerAndOuterCommitFailures(int failingCommit) {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            if (jmsRecoveryBrokerFaults.getCommitAttempts() == failingCommit) {
                throw new TransactionRolledBackException("Injected commit failure after an attempt to bind a different transaction");
            }
        });

        assertThrows(SynchedLocalTransactionFailedException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery("message", () -> transaction(() -> {
                    updateBusinessOutcome("SEND_FAILURE");
                    JmsMessage outerMessage = new JmsMessage();
                    outerMessage.setContent("outer-before");
                    send(outerMessage, InternalJmsMessage.MessageType.TEXT_MESSAGE);

                    inNewTransaction(() -> {
                        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
                        jmsRecoveryCapture.bindToCurrentTransaction();
                        assertEquals(synchronizations, TransactionSynchronizationManager.getSynchronizations());
                        JmsMessage innerMessage = new JmsMessage();
                        innerMessage.setContent("inner");
                        send(innerMessage, InternalJmsMessage.MessageType.TEXT_MESSAGE);
                        return null;
                    });

                    // Returning to the original transaction must not revive ownership invalidated by the inner bind.
                    jmsRecoveryCapture.bindToCurrentTransaction();
                    outerMessage.setContent("outer-after");
                    send(outerMessage, InternalJmsMessage.MessageType.TEXT_MESSAGE);
                })));

        assertEquals(failingCommit == 1 ? "SEND_ENQUEUED" : "SEND_FAILURE", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertEquals(failingCommit, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void nestedRecoveryCannotClaimOwnershipOfTheTransactionCommit() {
        assertThrows(SynchedLocalTransactionFailedException.class, () -> jmsRecoveryService.executeWithJmsRecovery("outer",
                () -> jmsRecoveryService.executeWithJmsRecovery("inner", () -> recordOutcome("WAITING_FOR_RETRY"))));

        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void ambientTransactionExecutesWithoutCapturingUnownedWork() {
        assertThrows(SynchedLocalTransactionFailedException.class, () -> new TransactionTemplate(platformTransactionManager)
                .executeWithoutResult(status -> jmsRecoveryService.executeWithJmsRecovery("message", () -> recordOutcome("ACKNOWLEDGED"))));

        assertEquals("ACKNOWLEDGED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void resumedCaptureCanRebindToTheOriginalTransactionAndExcludesRequiresNewMessages() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryCapture.openCaptureScope();
        try {
            transaction(() -> {
                jmsRecoveryCapture.captureMessage(internalMessage("outer-before"), queue);
                inNewTransaction(() -> {
                    jmsRecoveryCapture.captureMessage(internalMessage("inner"), queue);
                    return null;
                });
                List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
                jmsRecoveryCapture.bindToCurrentTransaction();
                assertEquals(synchronizations, TransactionSynchronizationManager.getSynchronizations());
                jmsRecoveryCapture.captureMessage(internalMessage("outer-after"), queue);
            });
            assertTrue(jmsRecoveryContext.canRecover());
            assertEquals(List.of("outer-before", "outer-after"), jmsRecoveryContext.getSnapshots().stream().map(JmsMessageSnapshot::content).toList());
        } finally {
            jmsRecoveryCapture.closeCaptureScope();
        }
    }

    private void transaction(Runnable action) {
        new TransactionTemplate(platformTransactionManager).executeWithoutResult(status -> {
            jmsRecoveryCapture.bindToCurrentTransaction();
            action.run();
        });
    }

    private <T> T inNewTransaction(Supplier<T> action) {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactionTemplate.execute(status -> action.get());
    }

    private void recordOutcome(String outcome) {
        transaction(() -> {
            updateBusinessOutcome(outcome);
            JmsMessage message = new JmsMessage();
            message.setContent(outcome);
            send(message, InternalJmsMessage.MessageType.TEXT_MESSAGE);
        });
    }

    private void updateBusinessOutcome(String outcome) {
        JmsRecoveryBatch businessOutcome = em.find(JmsRecoveryBatch.class, businessOutcomeId);
        businessOutcome.setMessageId(outcome);
        businessOutcome.setAttempts(businessOutcome.getAttempts() + 1);
    }

    private void send(JmsMessage message, InternalJmsMessage.MessageType messageType) {
        if (messageType == InternalJmsMessage.MessageType.MAP_MESSAGE) {
            jmsManager.sendMapMessageToQueue(message, queue);
        } else {
            jmsManager.sendMessageToQueue(message, queue);
        }
    }

    private InternalJmsMessage internalMessage(String content) {
        InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        internalJmsMessage.setContent(content);
        return internalJmsMessage;
    }

    private List<JmsRecoveryBatch> recoveryBatches() {
        return inRecoveryTransaction(() -> em.createQuery("select b from JmsRecoveryBatch b where b.entityId <> :businessOutcomeId", JmsRecoveryBatch.class)
                .setParameter("businessOutcomeId", businessOutcomeId).getResultList());
    }

    private void assertRolledBackWithoutRecovery() {
        JmsRecoveryBatch businessOutcome = readRecoveryBatch(businessOutcomeId);
        assertEquals("SEND_ENQUEUED", businessOutcome.getMessageId());
        assertEquals(1, businessOutcome.getAttempts());
        assertTrue(recoveryBatches().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }
}
