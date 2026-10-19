package eu.domibus.core.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.common.NotificationType;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.ProcessingType;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.jms.Queue;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Concurrent auto-scheduling of a message whose payloads complete at the same time
 * (e.g. several external references downloaded in parallel by {@code AsyncPayloadDownloadServiceImpl}).
 */
class MessageSchedulingServiceIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSchedulingServiceIT.class);

    private static final String CID_1 = "cid:payload1";
    private static final String CID_2 = "cid:payload2";
    private static final String XML_CONTENT = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world</hello>";

    @Autowired
    SubmissionUtil submissionUtil;

    @Autowired
    MessageSubmitter messageSubmitter;

    @Autowired
    MessageSchedulingService messageSchedulingService;

    @Autowired
    PartInfoService partInfoService;

    @Autowired
    UserMessageDao userMessageDao;

    @Autowired
    UserMessageLogDao userMessageLogDao;

    @Autowired
    BackendConnectorProvider backendConnectorProvider;

    @Autowired
    DomainContextProvider domainContextProvider;

    @Autowired
    PlatformTransactionManager transactionManager;

    BackendConnector<?, ?> backendConnector = Mockito.mock(BackendConnector.class);

    private Object savedJmsManager;

    private String messageId;

    @BeforeEach
    void before() throws Exception {
        Mockito.when(backendConnectorProvider.getBackendConnector(Mockito.any(String.class))).thenReturn((BackendConnector) backendConnector);
        Mockito.when(backendConnector.getRequiredNotifications()).thenReturn(NotificationType.DEFAULT_PUSH_NOTIFICATIONS);
        uploadPMode();

        // do not really send the message
        savedJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                // do nothing
            }
        });
    }

    @AfterEach
    void after() {
        itTestsService.resetBackJmsManager(savedJmsManager);
        if (messageId != null) {
            itTestsService.deleteAllMessages(messageId);
        }
    }

    @Test
    @Disabled("Payloads uploaded with MANUAL_UPLOAD are stored with 0 bytes because UserMessageValidatorSpiMock consumes the stream before it is persisted; the XML check on the clear MIME type now rejects the empty payload (DOM_014)")
    void scheduleIfAutoSendEnabled_concurrentPayloadCompletion_losingWorkerRetriesWithoutFailure() throws Exception {
        final Long messageEntityId = submitMessageWithTwoPayloadsToUpload();

        // both payloads are now available, as when 2 downloads complete at ~ the same time
        UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        partInfoService.storePayloadContent(userMessage, CID_1, content(), "text/xml", PayloadType.MANUAL_UPLOAD);
        partInfoService.storePayloadContent(userMessage, CID_2, content(), "text/xml", PayloadType.MANUAL_UPLOAD);
        final UserMessage detachedUserMessage = userMessageDao.findByEntityId(messageEntityId);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final Future<?>[] secondWorker = new Future<?>[1];

            // first worker: the CREATED -> SEND_ENQUEUED transition is done (version incremented) but not committed yet
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                UserMessageLog firstWorkerLog = userMessageLogDao.findByEntityId(messageEntityId);
                userMessageLogDao.setMessageStatus(firstWorkerLog, MessageStatus.SEND_ENQUEUED);
                userMessageLogDao.flush();

                // second worker: still sees the message in CREATED and tries the same transition
                secondWorker[0] = executor.submit(() -> {
                    domainContextProvider.setCurrentDomainWithValidation("default");
                    LOG.putMDC(DomibusLogger.MDC_DOMAIN, "default");
                    messageSchedulingService.scheduleIfAutoSendEnabled(detachedUserMessage);
                });
                // give the second worker time to read the message in CREATED (below the H2 lock timeout of 3s)
                sleep(1000);
            });

            // the second worker loses the race: its commit raises an ObjectOptimisticLockingFailureException;
            // it must be retried and skip the scheduling since the message is no longer in CREATED
            assertDoesNotThrow(() -> secondWorker[0].get(30, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(messageEntityId);
        assertEquals(MessageStatus.SEND_ENQUEUED, userMessageLog.getMessageStatus());
    }

    private Long submitMessageWithTwoPayloadsToUpload() throws Exception {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setAutoSendIfComplete(true);
        Submission.Payload template = submission.getPayloads().iterator().next();
        submission.getPayloads().clear();
        submission.addPayload(payloadWithoutContent(CID_1, template));
        submission.addPayload(payloadWithoutContent(CID_2, template));

        MessageSubmitResult submitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        messageId = submitResult.getAs4MessageId();

        UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
        assertEquals(MessageStatus.CREATED, userMessageLog.getMessageStatus());
        return submitResult.getMessageEntityId();
    }

    private Submission.Payload payloadWithoutContent(String contentId, Submission.Payload template) {
        Submission.Payload payload = new Submission.Payload(contentId, null, template.getPayloadProperties(), false, null, null);
        payload.setPayloadSize(-1);
        return payload;
    }

    private ByteArrayInputStream content() {
        return new ByteArrayInputStream(XML_CONTENT.getBytes(StandardCharsets.UTF_8));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
