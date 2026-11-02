package eu.domibus.core.jms.recovery;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptStatus;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.NotificationStatus;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.MessageSendFailedEvent;
import eu.domibus.common.MessageStatusChangeEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.sender.MessageSenderErrorHandler;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.core.message.attempt.MessageAttemptEntity;
import eu.domibus.core.message.dictionary.NotificationStatusDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.notification.PluginAsyncNotificationListener;
import eu.domibus.core.plugin.notification.PluginEventNotifierProvider;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.notification.PluginAsyncNotificationConfiguration;
import eu.domibus.test.common.BackendConnectorMock;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.TransactionRolledBackException;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SEND_MESSAGE_FAILURE_DELETE_PAYLOAD;
import static eu.domibus.test.common.BackendConnectorMock.BACKEND_CONNECTOR_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Exercises the dispatch error handler and its real retry transaction without an outer test transaction.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class SendFailureJmsRecoveryIT extends AbstractJmsRecoveryIT {

    private static final String DISPATCH_ERROR = "Injected dispatch failure";

    @Autowired
    private MessageSenderErrorHandler messageSenderErrorHandler;

    @Autowired
    private UpdateRetryLoggingService updateRetryLoggingService;

    @Autowired
    private UserMessageLogDefaultService userMessageLogDefaultService;

    @Autowired
    private MessageAttemptDao messageAttemptDao;

    @Autowired
    private NotificationStatusDao notificationStatusDao;

    @Autowired
    private ReliabilityService reliabilityService;

    @Autowired
    @Qualifier("backendNotificationService")
    private BackendNotificationService backendNotificationService;

    @Autowired
    private AsyncNotificationConfigurationService asyncNotificationConfigurationService;

    @Autowired
    private PluginEventNotifierProvider pluginEventNotifierProvider;

    @Autowired
    private AuthUtils authUtils;

    @Autowired
    private JmsUtil jmsUtil;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private PluginAsyncNotificationConfiguration pluginAsyncNotificationConfiguration;

    private BackendConnectorMock backendConnectorMockForNotifications;

    private BackendConnector<?, ?> originalBackendConnector;

    private boolean backendConnectorOverridden;

    private Object originalRetryBackendNotificationService;

    private Object originalLogBackendNotificationService;

    private Object originalAsyncNotificationConfigurations;

    private Map<String, String> originalMdcContext;

    private UserMessageLog userMessageLog;

    private LegConfiguration legConfiguration;

    private String messageId;

    private String queueName;

    @BeforeEach
    void prepareSendFailureNotification() throws Exception {
        originalMdcContext = MDC.getCopyOfContextMap();
        uploadPMode();
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        setRecoveryProperty(DOMIBUS_SEND_MESSAGE_FAILURE_DELETE_PAYLOAD, "false");
        messageId = UUID.randomUUID() + "@send-failure-recovery.domibus.eu";
        queueName = "domibus.jms.recovery.send.failure.it." + UUID.randomUUID();
        createRecoveryQueue(queueName);

        // Persist a pending sender without submitting dispatch work to the application's queues.
        userMessageLog = itTestsService.createUserMessageAndUserMessageLog(messageId, new Date(),
                eu.domibus.common.MSHRole.SENDING, eu.domibus.common.MessageStatus.WAITING_FOR_RETRY,
                false, true, "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC", null, false);
        inRecoveryTransaction(() -> {
            UserMessageLog pendingMessageLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            pendingMessageLog.setBackend(BACKEND_CONNECTOR_NAME);
            pendingMessageLog.setSendAttempts(0);
            pendingMessageLog.setSendAttemptsMax(1);
            pendingMessageLog.setAsyncNotificationOverride(true);
            pendingMessageLog.setNotificationStatus(notificationStatusDao.findByValue(NotificationStatus.REQUIRED));
            return null;
        });
        legConfiguration = pModeProvider.getLegConfiguration(userMessageLog.getUserMessage(), MSHRole.SENDING, ProcessingType.PUSH);

        backendConnectorMockForNotifications = spy(new BackendConnectorMock(BACKEND_CONNECTOR_NAME));
        pluginAsyncNotificationConfiguration = new PluginAsyncNotificationConfiguration(
                backendConnectorMockForNotifications, new ActiveMQQueue(queueName));
        originalBackendConnector = backendConnectorProvider.getBackendConnector(BACKEND_CONNECTOR_NAME);
        doReturn(backendConnectorMockForNotifications).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
        backendConnectorOverridden = true;

        // The shared IT context uses synchronous notifications; exercise production async publication here.
        originalRetryBackendNotificationService = ReflectionTestUtils.getField(updateRetryLoggingService, "backendNotificationService");
        ReflectionTestUtils.setField(updateRetryLoggingService, "backendNotificationService", backendNotificationService);
        originalLogBackendNotificationService = ReflectionTestUtils.getField(userMessageLogDefaultService, "backendNotificationService");
        ReflectionTestUtils.setField(userMessageLogDefaultService, "backendNotificationService", backendNotificationService);
        originalAsyncNotificationConfigurations = ReflectionTestUtils.getField(asyncNotificationConfigurationService, "asyncNotificationConfigurations");
        ReflectionTestUtils.setField(asyncNotificationConfigurationService, "asyncNotificationConfigurations", List.of(pluginAsyncNotificationConfiguration));
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
    }

    @AfterEach
    void restoreSendFailureNotification() {
        try {
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
            }
            if (messageId != null) {
                // Deletion sends notifications too; keep this message's async queue configured until it is deleted.
                itTestsService.deleteAllMessages(messageId);
            }
            if (jmsRecoveryBrokerFaults != null) {
                while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                    // Also drain deletion notifications; no application listener consumes the isolated test queue.
                }
            }
        } finally {
            try {
                if (originalRetryBackendNotificationService != null) {
                    ReflectionTestUtils.setField(updateRetryLoggingService, "backendNotificationService", originalRetryBackendNotificationService);
                }
                if (originalLogBackendNotificationService != null) {
                    ReflectionTestUtils.setField(userMessageLogDefaultService, "backendNotificationService", originalLogBackendNotificationService);
                }
                if (originalAsyncNotificationConfigurations != null) {
                    ReflectionTestUtils.setField(asyncNotificationConfigurationService, "asyncNotificationConfigurations", originalAsyncNotificationConfigurations);
                }
                if (backendConnectorOverridden) {
                    doReturn(originalBackendConnector).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
                }
            } finally {
                backendConnectorMock.clear();
                if (originalMdcContext == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(originalMdcContext);
                }
            }
        }
    }

    @Test
    void recoversFailureAndStatusNotificationsWithoutChangingTheCommittedRetryOutcome() throws Exception {
        failJmsCommitAfterCheckingCommittedOutcome();

        assertDoesNotThrow(this::handleDispatchError);

        assertCommittedSendFailure();
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertNull(backendConnectorMockForNotifications.getMessageSendFailedEvent());
        JmsRecoveryBatch batch = assertFailureNotificationsCaptured();

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        PluginAsyncNotificationListener pluginAsyncNotificationListener = new PluginAsyncNotificationListener(
                domainContextProvider, pluginAsyncNotificationConfiguration, pluginEventNotifierProvider, authUtils, objectMapper, jmsUtil);
        for (NotificationType notificationType : List.of(NotificationType.MESSAGE_SEND_FAILURE, NotificationType.MESSAGE_STATUS_CHANGE)) {
            Message notification = jmsRecoveryBrokerFaults.receive(queueName);
            assertNotNull(notification);
            assertEquals(messageId, notification.getStringProperty(MessageConstants.MESSAGE_ID));
            assertEquals(notificationType.name(), notification.getStringProperty(MessageConstants.NOTIFICATION_TYPE));
            pluginAsyncNotificationListener.onMessage(notification);
        }
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        ArgumentCaptor<MessageSendFailedEvent> failureEvent = ArgumentCaptor.forClass(MessageSendFailedEvent.class);
        verify(backendConnectorMockForNotifications).messageSendFailed(failureEvent.capture());
        assertEquals(messageId, failureEvent.getValue().getMessageId());
        assertEquals(userMessageLog.getEntityId(), failureEvent.getValue().getMessageEntityId());
        ArgumentCaptor<MessageStatusChangeEvent> statusEvent = ArgumentCaptor.forClass(MessageStatusChangeEvent.class);
        verify(backendConnectorMockForNotifications).messageStatusChanged(statusEvent.capture());
        assertEquals(messageId, statusEvent.getValue().getMessageId());
        assertEquals(eu.domibus.common.MessageStatus.WAITING_FOR_RETRY, statusEvent.getValue().getFromStatus());
        assertEquals(eu.domibus.common.MessageStatus.SEND_FAILURE, statusEvent.getValue().getToStatus());
        assertCommittedSendFailure();
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void disabledRecoveryKeepsTheOriginalErrorHandlingWithoutSchedulingNotifications() {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        failJmsCommitAfterCheckingCommittedOutcome();

        assertDoesNotThrow(this::handleDispatchError);

        assertCommittedSendFailure();
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void notificationSendFailureRollsBackTheRetryOutcomeWithoutCreatingRecoveryWork() {
        jmsRecoveryBrokerFaults.setBeforeSend(() -> {
            throw new JMSException("Injected notification send failure before database commit");
        });

        assertDoesNotThrow(this::handleDispatchError);

        inRecoveryTransaction(() -> {
            UserMessageLog unchangedMessageLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            assertEquals(MessageStatus.WAITING_FOR_RETRY, unchangedMessageLog.getMessageStatus());
            assertEquals(0, unchangedMessageLog.getSendAttempts());
            assertEquals(NotificationStatus.REQUIRED, unchangedMessageLog.getNotificationStatus().getStatus());
            assertTrue(messageAttemptDao.findByMessageId(messageId, MSHRole.SENDING).isEmpty());
            return null;
        });
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void reliabilitySendFailureRetainsItsExistingTransactionCapture() {
        failJmsCommitAfterCheckingCommittedOutcome();
        MessageAttempt messageAttempt = new MessageAttempt();
        messageAttempt.setMessageId(messageId);
        messageAttempt.setStartDate(new Timestamp(System.currentTimeMillis()));
        messageAttempt.setStatus(MessageAttemptStatus.ERROR);
        messageAttempt.setError(DISPATCH_ERROR);
        ReliabilityDTO reliabilityDTO = new ReliabilityDTO(userMessageLog.getUserMessage(), userMessageLog,
                ReliabilityChecker.CheckResult.SEND_FAIL, (String) null, null, null, legConfiguration,
                messageAttempt, new JMSException(DISPATCH_ERROR));

        JmsPostCommitException failure = assertThrows(JmsPostCommitException.class,
                () -> jmsRecoveryService.executeWithJmsRecovery(messageId, () -> reliabilityService.handleReliability(reliabilityDTO)));

        assertInstanceOf(SynchedLocalTransactionFailedException.class, failure.getCause());
        assertCommittedSendFailure();
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertFailureNotificationsCaptured();
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    private void handleDispatchError() {
        MDC.put(DomibusLogger.MDC_PROPERTY_PREFIX + DomibusLogger.MDC_MESSAGE_ID, messageId);
        messageSenderErrorHandler.handleError(new JMSException(DISPATCH_ERROR));
    }

    private void failJmsCommitAfterCheckingCommittedOutcome() {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertCommittedSendFailure();
            throw new TransactionRolledBackException("Injected local JMS commit failure after retry logging committed");
        });
    }

    private void assertCommittedSendFailure() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transactionTemplate.executeWithoutResult(status -> {
            UserMessageLog committedMessageLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            assertEquals(MessageStatus.SEND_FAILURE, committedMessageLog.getMessageStatus());
            assertEquals(1, committedMessageLog.getSendAttempts());
            assertEquals(NotificationStatus.NOTIFIED, committedMessageLog.getNotificationStatus().getStatus());
            assertNotNull(committedMessageLog.getFailed());
            List<MessageAttemptEntity> attempts = messageAttemptDao.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(1, attempts.size());
            MessageAttemptEntity messageAttemptEntity = attempts.get(0);
            assertEquals(MessageAttemptStatus.ERROR, messageAttemptEntity.getStatus());
            assertEquals(DISPATCH_ERROR, messageAttemptEntity.getError());
            assertNotNull(messageAttemptEntity.getStartDate());
            assertNotNull(messageAttemptEntity.getEndDate());
        });
    }

    private JmsRecoveryBatch assertFailureNotificationsCaptured() {
        List<Long> batchIds = findDueRecoveryBatchIds();
        assertEquals(1, batchIds.size());
        JmsRecoveryBatch batch = readRecoveryBatch(batchIds.get(0));
        assertEquals(messageId, batch.getMessageId());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batch);
        assertEquals(List.of(NotificationType.MESSAGE_SEND_FAILURE.name(), NotificationType.MESSAGE_STATUS_CHANGE.name()),
                snapshots.stream().map(snapshot -> snapshot.properties().get(MessageConstants.NOTIFICATION_TYPE)).toList());
        assertTrue(snapshots.stream().allMatch(snapshot -> queueName.equals(snapshot.destination())));
        return batch;
    }

    private List<Long> findDueRecoveryBatchIds() {
        return jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10);
    }
}
