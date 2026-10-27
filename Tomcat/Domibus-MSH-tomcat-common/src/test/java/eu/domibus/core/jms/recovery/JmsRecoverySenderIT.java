package eu.domibus.core.jms.recovery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.messaging.MessageConstants;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.jms.TextMessage;
import jakarta.jms.TransactionRolledBackException;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.support.destination.JndiDestinationResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * Verifies queue routing and sender selection through capture, persisted snapshots and broker replay.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoverySenderIT extends AbstractJmsRecoveryIT {

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    private ConfigurableApplicationContext configurableApplicationContext;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsTemplate jmsTemplateForCustomSender;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaultsForCustomSender;

    private Object originalJndiDestinationResolver;

    private boolean jndiDestinationResolverOverridden;

    private Queue queue;

    private String queueName;

    private String originalQueueName;

    private String queueBeanName;

    private String senderBeanName;

    private long businessOutcomeId;

    @BeforeEach
    void prepareSenderRecovery() throws Exception {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        String uniqueId = UUID.randomUUID().toString();
        queueName = "domibus.jms.recovery.sender.it." + uniqueId;
        originalQueueName = "domibus.jms.recovery.metadata.it." + uniqueId;
        queueBeanName = "jmsRecoveryQueueIT-" + uniqueId;
        senderBeanName = "jmsRecoverySenderIT-" + uniqueId;
        queue = createRecoveryQueue(queueName);
        createRecoveryQueue(originalQueueName);

        jmsTemplateForCustomSender = new JmsTemplate(jmsTemplate.getConnectionFactory());
        jmsTemplateForCustomSender.setSessionTransacted(true);
        jmsTemplateForCustomSender.setExplicitQosEnabled(true);
        jmsTemplateForCustomSender.setPriority(8);
        jmsTemplateForCustomSender.setDeliveryMode(DeliveryMode.NON_PERSISTENT);
        jmsTemplateForCustomSender.setTimeToLive(120000);
        configurableApplicationContext.getBeanFactory().registerSingleton(senderBeanName, jmsTemplateForCustomSender);
        configurableApplicationContext.getBeanFactory().registerSingleton(queueBeanName, queue);
        jmsRecoveryBrokerFaultsForCustomSender = new JmsRecoveryBrokerFaults(jmsTemplateForCustomSender);
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);

        // String routing must retain its argument even when originalQueue enrichment resolves to a different name.
        originalJndiDestinationResolver = ReflectionTestUtils.getField(jmsManager, "jndiDestinationResolver");
        JndiDestinationResolver jndiDestinationResolver = mock(JndiDestinationResolver.class);
        when(jndiDestinationResolver.resolveDestinationName(any(), eq(queueName), eq(false)))
                .thenReturn(new ActiveMQQueue(originalQueueName));
        ReflectionTestUtils.setField(jmsManager, "jndiDestinationResolver", jndiDestinationResolver);
        jndiDestinationResolverOverridden = true;

        // An exhausted row represents an independent business outcome and is never selected for replay.
        businessOutcomeId = jmsRecoveryPersistenceService.saveRecoveryBatch("BEFORE_COMMIT", List.of());
        inRecoveryTransaction(() -> {
            JmsRecoveryBatch businessOutcome = jmsRecoveryBatchDao.read(businessOutcomeId);
            businessOutcome.setExhausted(true);
            return null;
        });
    }

    @AfterEach
    void restoreSenderConfiguration() {
        try {
            if (jmsRecoveryBrokerFaultsForCustomSender != null) {
                jmsRecoveryBrokerFaultsForCustomSender.close();
            }
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
                drainQueue(queueName);
                drainQueue(originalQueueName);
            }
        } finally {
            if (jndiDestinationResolverOverridden) {
                ReflectionTestUtils.setField(jmsManager, "jndiDestinationResolver", originalJndiDestinationResolver);
            }
            DefaultSingletonBeanRegistry defaultSingletonBeanRegistry =
                    (DefaultSingletonBeanRegistry) configurableApplicationContext.getBeanFactory();
            if (senderBeanName != null) {
                defaultSingletonBeanRegistry.destroySingleton(senderBeanName);
            }
            if (queueBeanName != null) {
                defaultSingletonBeanRegistry.destroySingleton(queueBeanName);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = InternalJmsMessage.MessageType.class, names = {"TEXT_MESSAGE", "MAP_MESSAGE"})
    void defaultStringDestinationsRetainTheirOriginalNameDuringCaptureAndReplay(InternalJmsMessage.MessageType messageType) throws JMSException {
        failCommit(jmsRecoveryBrokerFaults);
        assertThrows(JmsPostCommitException.class, () -> recordBusinessOutcome(() -> {
            if (messageType == InternalJmsMessage.MessageType.TEXT_MESSAGE) {
                jmsManager.sendMessageToQueue(notification(), queueName);
            } else {
                jmsManager.sendMapMessageToQueue(notification(), queueName);
            }
        }));

        JmsRecoveryBatch batch = onlyPendingBatch();
        JmsMessageSnapshot snapshot = jmsRecoveryPersistenceService.deserializeSnapshots(batch).getFirst();
        assertEquals(queueName, snapshot.destination());
        assertEquals(originalQueueName, snapshot.properties().get(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertNull(snapshot.destinationBean());
        assertNull(snapshot.jmsOperationsBeanName());
        assertEquals(messageType, snapshot.messageType());

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        assertNotification(messageType, originalQueueName);
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertEquals(0, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(originalQueueName));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void registeredCustomSenderAndItsQosAreUsedForStringAndQueueReplay(boolean stringDestination) throws JMSException {
        failCommit(jmsRecoveryBrokerFaultsForCustomSender);
        assertThrows(JmsPostCommitException.class, () -> recordBusinessOutcome(() -> sendUsingCustomSender(stringDestination)));

        JmsRecoveryBatch batch = onlyPendingBatch();
        JmsMessageSnapshot snapshot = jmsRecoveryPersistenceService.deserializeSnapshots(batch).getFirst();
        assertEquals(senderBeanName, snapshot.jmsOperationsBeanName());
        assertEquals(stringDestination ? null : queueBeanName, snapshot.destinationBean());
        assertEquals(queueName, snapshot.destination());
        assertEquals(stringDestination ? originalQueueName : queueName,
                snapshot.properties().get(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));

        jmsRecoveryBrokerFaultsForCustomSender.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        Message notification = assertNotification(InternalJmsMessage.MessageType.MAP_MESSAGE,
                stringDestination ? originalQueueName : queueName);
        assertEquals(8, notification.getJMSPriority());
        assertEquals(DeliveryMode.NON_PERSISTENT, notification.getJMSDeliveryMode());
        assertEquals(120000, notification.getJMSExpiration() - notification.getJMSTimestamp());
        assertEquals(2, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
        assertEquals(2, jmsRecoveryBrokerFaultsForCustomSender.getCommitAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(originalQueueName));
    }

    @Test
    void unregisteredQueueWithDefaultSenderIsCapturedAndReplayedUsingItsPhysicalName() throws JMSException {
        ((DefaultSingletonBeanRegistry) configurableApplicationContext.getBeanFactory()).destroySingleton(queueBeanName);
        failCommit(jmsRecoveryBrokerFaults);

        assertThrows(JmsPostCommitException.class,
                () -> recordBusinessOutcome(() -> jmsManager.sendMessageToQueue(notification(), queue)));

        JmsRecoveryBatch batch = onlyPendingBatch();
        JmsMessageSnapshot snapshot = jmsRecoveryPersistenceService.deserializeSnapshots(batch).getFirst();
        assertEquals(queueName, snapshot.destination());
        assertEquals(queueName, snapshot.properties().get(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertNull(snapshot.destinationBean());
        assertNull(snapshot.jmsOperationsBeanName());

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        assertNotification(InternalJmsMessage.MessageType.TEXT_MESSAGE, queueName);
        assertEquals(2, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertEquals(0, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(originalQueueName));
    }

    @Test
    void unregisteredQueueWithCustomSenderDisablesRecoveryWithoutPreventingTheBusinessSend() {
        ((DefaultSingletonBeanRegistry) configurableApplicationContext.getBeanFactory()).destroySingleton(queueBeanName);
        failCommit(jmsRecoveryBrokerFaultsForCustomSender);

        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> recordBusinessOutcome(() -> sendUsingCustomSender(false)));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        assertEquals("COMMITTED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(findDueBatchIds().isEmpty());
        assertEquals(1, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
        assertEquals(1, jmsRecoveryBrokerFaultsForCustomSender.getCommitAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void missingCustomSenderRetainsTheBatchWithoutReroutingThroughTheDefaultSender() {
        failCommit(jmsRecoveryBrokerFaultsForCustomSender);
        assertThrows(JmsPostCommitException.class, () -> recordBusinessOutcome(() -> sendUsingCustomSender(true)));
        JmsRecoveryBatch batch = onlyPendingBatch();
        ((DefaultSingletonBeanRegistry) configurableApplicationContext.getBeanFactory()).destroySingleton(senderBeanName);
        jmsRecoveryBrokerFaultsForCustomSender.setBeforeCommit(() -> { });

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch pendingBatch = readRecoveryBatch(batch.getEntityId());
        assertNotNull(pendingBatch);
        assertEquals(1, pendingBatch.getAttempts());
        assertEquals(DomibusJMSException.class.getName(), pendingBatch.getLastError());
        assertEquals(batch.getSnapshots(), pendingBatch.getSnapshots());
        assertEquals(1, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getSendAttempts());
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertNull(jmsRecoveryBrokerFaults.receive(originalQueueName));
    }

    @Test
    void mixedSendersRetainTheWholeBatchAfterPartialCommitAndMayRepeatEarlierDeliveries() throws JMSException {
        failCommit(jmsRecoveryBrokerFaultsForCustomSender);
        assertThrows(JmsPostCommitException.class, () -> recordBusinessOutcome(() -> {
            JmsMessage defaultSenderMessage = notification();
            defaultSenderMessage.setProperty("sender", "default");
            jmsManager.sendMessageToQueue(defaultSenderMessage, queueName);
            JmsMessage customSenderMessage = notification();
            customSenderMessage.setProperty("sender", "custom");
            jmsManager.sendMapMessageToQueue(customSenderMessage, queueName, jmsTemplateForCustomSender);
        }));

        assertEquals("COMMITTED", readRecoveryBatch(businessOutcomeId).getMessageId());
        List<Long> batchIds = findDueBatchIds();
        assertEquals(1, batchIds.size());
        JmsRecoveryBatch batch = readRecoveryBatch(batchIds.getFirst());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batch);
        assertEquals(List.of("default", "custom"), snapshots.stream().map(snapshot -> snapshot.properties().get("sender")).toList());
        assertNull(snapshots.get(0).jmsOperationsBeanName());
        assertEquals(senderBeanName, snapshots.get(1).jmsOperationsBeanName());
        assertEquals("default", assertInstanceOf(TextMessage.class, jmsRecoveryBrokerFaults.receive(queueName)).getStringProperty("sender"));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));

        // Separate connection factories commit independently; replay can repeat an already committed publication.
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        JmsRecoveryBatch retainedBatch = readRecoveryBatch(batch.getEntityId());
        assertNotNull(retainedBatch);
        assertEquals(1, retainedBatch.getAttempts());
        assertEquals(SynchedLocalTransactionFailedException.class.getName(), retainedBatch.getLastError());
        assertEquals(batch.getSnapshots(), retainedBatch.getSnapshots());
        assertEquals("default", assertInstanceOf(TextMessage.class, jmsRecoveryBrokerFaults.receive(queueName)).getStringProperty("sender"));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));

        jmsRecoveryBrokerFaultsForCustomSender.setBeforeCommit(() -> { });
        inRecoveryTransaction(() -> {
            jmsRecoveryBatchDao.read(batch.getEntityId()).setNextAttempt(new Date(System.currentTimeMillis() - 1000));
            return null;
        });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        Message firstNotification = jmsRecoveryBrokerFaults.receive(queueName);
        Message secondNotification = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(firstNotification);
        assertNotNull(secondNotification);
        assertEquals(Set.of("default", "custom"),
                Set.of(firstNotification.getStringProperty("sender"), secondNotification.getStringProperty("sender")));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertEquals(3, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertEquals(3, jmsRecoveryBrokerFaultsForCustomSender.getCommitAttempts());
        assertEquals("COMMITTED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void unsupportedSenderPreventsPartialRecoveryWhilePreservingTheCommittedOutcome() {
        failCommit(jmsRecoveryBrokerFaults);
        JmsOperations unsupportedSender = mock(JmsOperations.class, delegatesTo(jmsTemplate));

        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> recordBusinessOutcome(() -> {
                    jmsManager.sendMessageToQueue(notification(), queueName);
                    jmsManager.sendMapMessageToQueue(notification(), queueName, unsupportedSender);
                }));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        assertEquals("COMMITTED", readRecoveryBatch(businessOutcomeId).getMessageId());
        assertTrue(findDueBatchIds().isEmpty());
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void storedSnapshotsWithoutTheOptionalSenderFieldRemainReadableAndUseTheDefaultSender() throws Exception {
        InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        internalJmsMessage.setContent("notification-body");
        internalJmsMessage.setType("RECOVERY_TEST");
        internalJmsMessage.setJmsCorrelationId("correlation");
        internalJmsMessage.setProperty("BODY", "notification-property");
        internalJmsMessage.setProperty(MessageConstants.DOMAIN, domainContextProvider.getCurrentDomain().getCode());
        internalJmsMessage.setProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE, queueName);
        long batchId = jmsRecoveryPersistenceService.saveRecoveryBatch("old-format",
                List.of(JmsMessageSnapshot.snapshot(internalJmsMessage, queueName, null)));
        ObjectNode persistedContent = (ObjectNode) objectMapper.readTree(readRecoveryBatch(batchId).getSnapshots());
        ObjectNode snapshotContent = (ObjectNode) persistedContent.path("snapshots").get(0);
        snapshotContent.remove("jmsOperationsBeanName");
        inRecoveryTransaction(() -> {
            jmsRecoveryBatchDao.read(batchId).setSnapshots(persistedContent.toString());
            return null;
        });

        JmsMessageSnapshot snapshot = jmsRecoveryPersistenceService.deserializeSnapshots(readRecoveryBatch(batchId)).getFirst();

        assertNull(snapshot.jmsOperationsBeanName());
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());
        assertNull(readRecoveryBatch(batchId));
        assertNotification(InternalJmsMessage.MessageType.TEXT_MESSAGE, queueName);
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertEquals(0, jmsRecoveryBrokerFaultsForCustomSender.getSendAttempts());
    }

    private void recordBusinessOutcome(Runnable sendNotifications) {
        jmsRecoveryService.executeWithJmsRecovery("sender-message", () ->
                new TransactionTemplate(platformTransactionManager).executeWithoutResult(status -> {
                    jmsRecoveryCapture.bindToCurrentTransaction();
                    jmsRecoveryBatchDao.read(businessOutcomeId).setMessageId("COMMITTED");
                    sendNotifications.run();
                }));
    }

    private void sendUsingCustomSender(boolean stringDestination) {
        if (stringDestination) {
            jmsManager.sendMapMessageToQueue(notification(), queueName, jmsTemplateForCustomSender);
        } else {
            jmsManager.sendMapMessageToQueue(notification(), queue, jmsTemplateForCustomSender);
        }
    }

    private JmsMessage notification() {
        JmsMessage jmsMessage = new JmsMessage();
        jmsMessage.setContent("notification-body");
        jmsMessage.setType("RECOVERY_TEST");
        jmsMessage.setJmsCorrelationId("correlation");
        jmsMessage.setProperty("BODY", "notification-property");
        return jmsMessage;
    }

    private void failCommit(JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults) {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            throw new TransactionRolledBackException("Injected local JMS commit failure for sender recovery");
        });
    }

    private JmsRecoveryBatch onlyPendingBatch() {
        assertEquals("COMMITTED", readRecoveryBatch(businessOutcomeId).getMessageId());
        List<Long> batchIds = findDueBatchIds();
        assertEquals(1, batchIds.size());
        JmsRecoveryBatch batch = readRecoveryBatch(batchIds.getFirst());
        assertEquals(1, jmsRecoveryPersistenceService.deserializeSnapshots(batch).size());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
        return batch;
    }

    private List<Long> findDueBatchIds() {
        return jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10);
    }

    private Message assertNotification(InternalJmsMessage.MessageType messageType, String expectedOriginalQueue) throws JMSException {
        Message notification = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(notification);
        if (messageType == InternalJmsMessage.MessageType.TEXT_MESSAGE) {
            assertEquals("notification-body", assertInstanceOf(TextMessage.class, notification).getText());
        } else {
            assertInstanceOf(MapMessage.class, notification);
        }
        assertEquals("RECOVERY_TEST", notification.getJMSType());
        assertEquals("correlation", notification.getJMSCorrelationID());
        assertEquals("notification-property", notification.getStringProperty("BODY"));
        assertEquals(expectedOriginalQueue, notification.getStringProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertEquals(domainContextProvider.getCurrentDomain().getCode(), notification.getStringProperty(MessageConstants.DOMAIN));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        return notification;
    }

    private void drainQueue(String destination) {
        while (jmsRecoveryBrokerFaults.receive(destination) != null) {
            // No application listener consumes these isolated test queues.
        }
    }
}
