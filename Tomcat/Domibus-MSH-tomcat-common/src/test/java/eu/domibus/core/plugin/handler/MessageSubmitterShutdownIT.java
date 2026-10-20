package eu.domibus.core.plugin.handler;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.shutdown.ShutdownService;
import eu.domibus.common.MSHRole;
import eu.domibus.common.MessageStatus;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.ext.services.DomibusShutdownExtService;
import eu.domibus.messaging.DomibusStoppingException;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Queue;
import jakarta.jms.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static eu.domibus.jms.spi.InternalJMSConstants.SEND_MESSAGE_QUEUE;
import static eu.domibus.test.common.BackendConnectorMock.BACKEND_CONNECTOR_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

/**
 * Exercises plugin admission through the shared Spring submission service, database and broker.
 * Only the irreversible shutdown state is isolated so later integration tests can keep using the application.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class MessageSubmitterShutdownIT extends AbstractTomcatTestIT {

    @Autowired
    private Environment environment;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private DomibusShutdownExtService domibusShutdownExtService;

    @Autowired
    private MessageRetriever messageRetriever;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Autowired
    @Qualifier(SEND_MESSAGE_QUEUE)
    private Queue sendMessageQueue;

    private MessageSubmitterImpl messageSubmitterImpl;

    private DomibusShutdownService domibusShutdownService;

    private DomibusShutdownService originalDomibusShutdownService;

    private Object shutdownExtServiceTarget;

    private ShutdownService originalExtensionShutdownService;

    private BackendConnector<?, ?> originalBackendConnector;

    private String messageId;

    @BeforeEach
    void prepareSubmission() throws Exception {
        originalBackendConnector = backendConnectorProvider.getBackendConnector(BACKEND_CONNECTOR_NAME);
        doReturn(backendConnectorMock).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
        messageSubmitterImpl = AopTestUtils.getUltimateTargetObject(messageSubmitter);
        originalDomibusShutdownService = (DomibusShutdownService) ReflectionTestUtils.getField(
                messageSubmitterImpl, "domibusShutdownService");
        domibusShutdownService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", domibusShutdownService);
        shutdownExtServiceTarget = AopTestUtils.getUltimateTargetObject(domibusShutdownExtService);
        originalExtensionShutdownService = (ShutdownService) ReflectionTestUtils.getField(
                shutdownExtServiceTarget, "shutdownService");
        ReflectionTestUtils.setField(shutdownExtServiceTarget, "shutdownService", domibusShutdownService);
        uploadPMode();
    }

    @AfterEach
    void restoreSharedServices() throws JMSException {
        if (originalDomibusShutdownService != null) {
            ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", originalDomibusShutdownService);
        }
        if (originalExtensionShutdownService != null) {
            ReflectionTestUtils.setField(shutdownExtServiceTarget, "shutdownService", originalExtensionShutdownService);
        }
        doReturn(originalBackendConnector).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
        if (messageId != null) {
            try {
                while (receiveScheduledMessage() != null) {
                    // Remove only this test's dispatch messages before deleting their database record.
                }
            } finally {
                itTestsService.deleteAllMessages(messageId);
            }
        }
    }

    @Test
    void newSubmissionIsRejectedAfterShutdownStartsWithoutSchedulingDispatch() throws JMSException {
        Submission submission = createSubmission();
        assertFalse(domibusShutdownExtService.isStopping());
        domibusShutdownService.beginShutdown();

        DomibusStoppingException failure = assertThrows(DomibusStoppingException.class,
                () -> messageSubmitter.submitMessage(submission, BACKEND_CONNECTOR_NAME));
        assertTrue(failure.getMessage().contains("retry"));
        assertTrue(domibusShutdownExtService.isStopping(), "Plugins must observe the same shutdown signal as submission admission");
        Message scheduledMessage = receiveScheduledMessage();
        assertNull(scheduledMessage, "A rejected submission must not schedule dispatch");
    }

    @Test
    void legacySubmissionReceivesTheSameShutdownRejectionWithoutSchedulingDispatch() throws JMSException {
        Submission submission = createSubmission();
        domibusShutdownService.beginShutdown();

        assertThrows(DomibusStoppingException.class,
                () -> messageSubmitter.submit(submission, BACKEND_CONNECTOR_NAME));

        Message scheduledMessage = receiveScheduledMessage();
        assertNull(scheduledMessage, "A rejected legacy submission must not schedule dispatch");
    }

    @Test
    void submissionAlreadyReadingItsPayloadCompletesAfterShutdownStarts() throws Exception {
        Submission submission = createSubmission();
        Submission.Payload payload = submission.getPayloads().iterator().next();
        byte[] expectedPayload;
        try (InputStream content = payload.getPayloadDatahandler().getInputStream()) {
            expectedPayload = content.readAllBytes();
        }
        AtomicBoolean shutdownTriggered = new AtomicBoolean();
        DataHandler dataHandler = new DataHandler(payload.getPayloadDatahandler().getDataSource()) {
            @Override
            public InputStream getInputStream() throws IOException {
                if (shutdownTriggered.compareAndSet(false, true)) {
                    domibusShutdownService.beginShutdown();
                }
                return super.getInputStream();
            }
        };
        submission.getPayloads().clear();
        Submission.Payload shutdownPayload = new Submission.Payload(payload.getContentId(), dataHandler,
                payload.getPayloadProperties(), payload.isInBody(), payload.getDescription(), payload.getSchemaLocation());
        submission.addPayload(shutdownPayload);

        MessageSubmitResult result = messageSubmitter.submitMessage(submission, BACKEND_CONNECTOR_NAME);

        assertTrue(shutdownTriggered.get(), "Shutdown must start while submitMessage is consuming its payload");
        assertEquals(messageId, result.getAs4MessageId());
        assertEquals(MessageStatus.SEND_ENQUEUED, result.getMessageStatus());
        Submission savedSubmission = messageRetriever.browseMessage(messageId, MSHRole.SENDING);
        Submission.Payload savedPayload = savedSubmission.getPayloads().iterator().next();
        byte[] savedContent = readPayloadContent(savedPayload);
        assertArrayEquals(expectedPayload, savedContent);
        Message scheduledMessage = receiveScheduledMessage();
        assertNotNull(scheduledMessage, "An accepted submission must publish its dispatch message");
        String scheduledMessageId = scheduledMessage.getStringProperty(MessageConstants.MESSAGE_ID);
        assertEquals(messageId, scheduledMessageId);
    }

    private Submission createSubmission() {
        Submission submission = submissionUtil.createSubmission();
        messageId = submission.getMessageId();
        return submission;
    }

    private byte[] readPayloadContent(Submission.Payload payload) throws IOException {
        boolean compressed = payload.getPayloadProperties().stream().anyMatch(property ->
                MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getKey())
                        && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue()));
        try (InputStream storedContent = payload.getPayloadDatahandler().getInputStream();
             InputStream content = compressed ? new GZIPInputStream(storedContent) : storedContent) {
            return content.readAllBytes();
        }
    }

    private Message receiveScheduledMessage() throws JMSException {
        try (Connection connection = connectionFactory.createConnection();
             Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
             MessageConsumer consumer = session.createConsumer(sendMessageQueue, MessageConstants.MESSAGE_ID + "='" + messageId + "'")) {
            connection.start();
            return consumer.receive(100);
        }
    }
}
