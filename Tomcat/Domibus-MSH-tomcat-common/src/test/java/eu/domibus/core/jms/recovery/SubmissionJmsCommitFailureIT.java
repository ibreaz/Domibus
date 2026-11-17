package eu.domibus.core.jms.recovery;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.message.UnsentMessageSanitizingWorker;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.jms.TransactionRolledBackException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.SchedulerContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.test.common.BackendConnectorMock.BACKEND_CONNECTOR_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Verifies that a persisted UserMessage is recovered by JmsRecoveryBatchProcessor (or by UnsentMessageSanitizingWorker
 * when JMS recovery is disabled) after a local JMS commit failure during submission.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class SubmissionJmsCommitFailureIT extends AbstractJmsRecoveryIT {

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private MessageRetriever messageRetriever;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private UserMessageDefaultService userMessageDefaultService;

    @Autowired
    private AutowireCapableBeanFactory autowireCapableBeanFactory;

    @Autowired
    private DomainService domainService;

    @Autowired
    private TsidUtil tsidUtil;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private Queue originalSendMessageQueue;

    private BackendConnector<?, ?> originalBackendConnector;

    private String queueName;

    private String messageId;

    @BeforeEach
    void prepareSubmissionCommitFailure() throws Exception {
        uploadPMode();
        originalBackendConnector = backendConnectorProvider.getBackendConnector(BACKEND_CONNECTOR_NAME);
        doReturn(backendConnectorMock).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
        queueName = "domibus.jms.recovery.submission.it." + UUID.randomUUID();
        Queue queue = createRecoveryQueue(queueName);
        originalSendMessageQueue = (Queue) ReflectionTestUtils.getField(userMessageDefaultService, "sendMessageQueue");
        ReflectionTestUtils.setField(userMessageDefaultService, "sendMessageQueue", queue);
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        setRecoveryProperty(DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES, "0");
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
    }

    @AfterEach
    void restoreSubmissionState() {
        try {
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
                while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                    // Only this test uses this queue; application dispatch listeners cannot consume it.
                }
            }
        } finally {
            if (originalSendMessageQueue != null) {
                ReflectionTestUtils.setField(userMessageDefaultService, "sendMessageQueue", originalSendMessageQueue);
            }
            doReturn(originalBackendConnector).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
            if (messageId != null) {
                itTestsService.deleteAllMessages(messageId);
            }
        }
    }

    @Test
    void jmsRecoveryReplaysCommittedSubmissionAfterSynchronizedJmsCommitFails() throws Exception {
        Submission submission = submissionUtil.createSubmission();
        messageId = submission.getMessageId();
        byte[] expectedPayload = readPayload(submission);
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertCommittedSubmission();
            throw new TransactionRolledBackException("Injected local JMS commit failure after submission database commit");
        });

        MessageSubmitResult submitResult = messageSubmitter.submitMessage(submission, BACKEND_CONNECTOR_NAME);

        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        Long messageEntityId = assertCommittedSubmission();
        assertNotNull(submitResult);
        assertEquals(messageId, submitResult.getAs4MessageId());
        assertEquals(messageEntityId, submitResult.getMessageEntityId());
        assertEquals(eu.domibus.common.MessageStatus.SEND_ENQUEUED, submitResult.getMessageStatus());
        Submission storedSubmission = messageRetriever.browseMessage(messageId, eu.domibus.common.MSHRole.SENDING);
        byte[] storedPayload = readPayload(storedSubmission);
        assertArrayEquals(expectedPayload, storedPayload);
        assertNull(jmsRecoveryBrokerFaults.receive(queueName), "The failed JMS transaction must not publish dispatch");

        List<JmsRecoveryBatch> batches = inRecoveryTransaction(
                () -> em.createQuery("select b from JmsRecoveryBatch b", JmsRecoveryBatch.class).getResultList());
        assertEquals(1, batches.size());
        assertEquals(messageId, batches.get(0).getMessageId());

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        Message recoveredDispatch = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(recoveredDispatch, "JMS recovery must publish the committed submission for dispatch");
        assertEquals(messageId, recoveredDispatch.getStringProperty(MessageConstants.MESSAGE_ID));
        assertEquals(messageEntityId.toString(), recoveredDispatch.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName), "One recovery execution must publish only one dispatch");
        assertTrue(inRecoveryTransaction(
                () -> em.createQuery("select b from JmsRecoveryBatch b", JmsRecoveryBatch.class).getResultList()).isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void sanitizerDispatchesCommittedSubmissionAfterSynchronizedJmsCommitFailsWhenJmsRecoveryDisabled() throws Exception {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        Submission submission = submissionUtil.createSubmission();
        messageId = submission.getMessageId();
        byte[] expectedPayload = readPayload(submission);
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertCommittedSubmission();
            throw new TransactionRolledBackException("Injected local JMS commit failure after submission database commit");
        });

        assertThrows(SynchedLocalTransactionFailedException.class,
                () -> messageSubmitter.submitMessage(submission, BACKEND_CONNECTOR_NAME));

        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        Long messageEntityId = assertCommittedSubmission();
        Submission storedSubmission = messageRetriever.browseMessage(messageId, eu.domibus.common.MSHRole.SENDING);
        byte[] storedPayload = readPayload(storedSubmission);
        assertArrayEquals(expectedPayload, storedPayload);
        assertNull(jmsRecoveryBrokerFaults.receive(queueName), "The failed JMS transaction must not publish dispatch");

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        UnsentMessageSanitizingWorker unsentMessageSanitizingWorker = createSanitizerAfterEligibilityThreshold();
        executeSanitizer(unsentMessageSanitizingWorker);

        Message recoveredDispatch = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(recoveredDispatch, "The sanitizer must publish the committed submission for dispatch");
        assertEquals(messageId, recoveredDispatch.getStringProperty(MessageConstants.MESSAGE_ID));
        assertEquals(messageEntityId.toString(), recoveredDispatch.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName), "One sanitizer execution must publish only one dispatch");
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void nestedSubmissionInsideBoundOuterTransactionPreservesOuterRecoveryScope() throws Exception {
        String outerMessageId = "outer-" + UUID.randomUUID() + "@domibus.eu";
        Submission nestedSubmission = submissionUtil.createSubmission();
        messageId = nestedSubmission.getMessageId();
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertCommittedSubmission();
            throw new TransactionRolledBackException("Injected local JMS commit failure after outer transaction with nested submission commits");
        });

        TransactionTemplate outerTransaction = new TransactionTemplate(platformTransactionManager);
        outerTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        jmsRecoveryService.executeWithJmsRecovery(outerMessageId, () -> outerTransaction.executeWithoutResult(status -> {
            jmsRecoveryCapture.bindToCurrentTransaction();
            JmsMessage outerNotification = new JmsMessage();
            outerNotification.setContent("outer-notification");
            outerNotification.setProperty("messageId", "outer-notification");
            jmsManager.sendMessageToQueue(outerNotification, queueName);
            try {
                messageSubmitter.submitMessage(nestedSubmission, BACKEND_CONNECTOR_NAME);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }), failure -> {
            // Simulates UserMessageHandlerServiceImpl preserving the committed incoming message when JMS commit fails.
        });

        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        Long nestedEntityId = assertCommittedSubmission();
        assertNull(jmsRecoveryBrokerFaults.receive(queueName), "The failed JMS transaction must not publish any messages");

        List<JmsRecoveryBatch> batches = inRecoveryTransaction(
                () -> em.createQuery("select b from JmsRecoveryBatch b", JmsRecoveryBatch.class).getResultList());
        assertEquals(1, batches.size(), "Outer recovery scope must not be invalidated by nested submission");
        assertEquals(outerMessageId, batches.get(0).getMessageId());

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        Message recoveredOuter = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(recoveredOuter, "Outer notification must be recovered");
        assertEquals("outer-notification", recoveredOuter.getStringProperty("messageId"));

        Message recoveredNestedDispatch = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(recoveredNestedDispatch, "Nested submission dispatch must be recovered with the outer batch");
        assertEquals(messageId, recoveredNestedDispatch.getStringProperty(MessageConstants.MESSAGE_ID));
        assertEquals(nestedEntityId.toString(), recoveredNestedDispatch.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    private Long assertCommittedSubmission() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactionTemplate.execute(status -> {
            UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId);
            assertNotNull(userMessageLog, "Submission must be visible in a separate committed transaction");
            assertEquals(MessageStatus.SEND_ENQUEUED, userMessageLog.getMessageStatus());
            assertEquals(0, userMessageLog.getSendAttempts());
            return userMessageLog.getEntityId();
        });
    }

    private UnsentMessageSanitizingWorker createSanitizerAfterEligibilityThreshold() {
        int ignoreMinutes = domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES);
        int maxRetryTimeout = pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);
        assertTrue(maxRetryTimeout >= 0, "The uploaded PMode must enable PUSH sanitizing");
        ZonedDateTime sanitizerTime = ZonedDateTime.now(ZoneOffset.UTC).plusMinutes(ignoreMinutes + maxRetryTimeout + 1L);
        ZonedDateTime receivedCutoffTime = sanitizerTime.minusMinutes(ignoreMinutes);
        Date receivedCutoff = Date.from(receivedCutoffTime.toInstant());
        ZonedDateTime entityIdCutoffTime = sanitizerTime.minusMinutes(ignoreMinutes + maxRetryTimeout);
        long entityIdCutoff = tsidUtil.zonedTimeDateToMaxTsid(entityIdCutoffTime);
        List<UserMessageLogDto> eligibleMessages = userMessageLogDao.findUnsentMessageIds(receivedCutoff, entityIdCutoff, 20000);
        List<String> eligibleMessageIds = eligibleMessages.stream().map(UserMessageLogDto::getMessageId).toList();
        assertEquals(List.of(messageId), eligibleMessageIds, "Do not dispatch unrelated shared-fixture messages");

        // Advance only this job's age calculations; the database, broker and dispatch service remain real.
        DateUtil sanitizerDateUtil = mock(DateUtil.class);
        when(sanitizerDateUtil.getDateMinutesAgo(ignoreMinutes)).thenReturn(receivedCutoff);
        TsidUtil sanitizerTsidUtil = mock(TsidUtil.class);
        when(sanitizerTsidUtil.createMaxEntityId(anyInt())).thenAnswer(invocation -> {
            ZonedDateTime cutoffTime = sanitizerTime.minusMinutes(invocation.getArgument(0, Integer.class));
            return tsidUtil.zonedTimeDateToMaxTsid(cutoffTime);
        });
        when(sanitizerTsidUtil.createMinEntityId(anyInt())).thenAnswer(invocation -> {
            ZonedDateTime cutoffTime = sanitizerTime.minusMinutes(invocation.getArgument(0, Integer.class));
            return tsidUtil.zonedTimeDateToTsid(cutoffTime);
        });
        UnsentMessageSanitizingWorker unsentMessageSanitizingWorker = autowireCapableBeanFactory.createBean(UnsentMessageSanitizingWorker.class);
        ReflectionTestUtils.setField(unsentMessageSanitizingWorker, "dateUtil", sanitizerDateUtil);
        ReflectionTestUtils.setField(unsentMessageSanitizingWorker, "tsidUtil", sanitizerTsidUtil);
        return unsentMessageSanitizingWorker;
    }

    private void executeSanitizer(UnsentMessageSanitizingWorker unsentMessageSanitizingWorker) throws Exception {
        Domain domain = domainContextProvider.getCurrentDomain();
        Scheduler scheduler = mock(Scheduler.class);
        String schedulerName = domainService.getSchedulerName(domain);
        when(scheduler.getSchedulerName()).thenReturn(schedulerName);
        SchedulerContext schedulerContext = new SchedulerContext();
        when(scheduler.getContext()).thenReturn(schedulerContext);
        when(scheduler.isStarted()).thenReturn(true);
        JobExecutionContext jobExecutionContext = mock(JobExecutionContext.class);
        when(jobExecutionContext.getScheduler()).thenReturn(scheduler);
        JobDataMap jobDataMap = new JobDataMap();
        when(jobExecutionContext.getMergedJobDataMap()).thenReturn(jobDataMap);
        JobDetail jobDetail = JobBuilder.newJob(UnsentMessageSanitizingWorker.class)
                .withIdentity("submission-commit-failure-sanitizer").build();
        when(jobExecutionContext.getJobDetail()).thenReturn(jobDetail);
        try {
            unsentMessageSanitizingWorker.execute(jobExecutionContext);
        } finally {
            domainContextProvider.setCurrentDomain(domain);
            setAuth();
        }
    }

    private byte[] readPayload(Submission submission) throws Exception {
        Submission.Payload payload = submission.getPayloads().iterator().next();
        boolean compressed = payload.getPayloadProperties().stream().anyMatch(property ->
                MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getKey())
                        && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue()));
        try (InputStream storedContent = payload.getPayloadDatahandler().getInputStream();
             InputStream content = compressed ? new GZIPInputStream(storedContent) : storedContent) {
            return content.readAllBytes();
        }
    }
}
