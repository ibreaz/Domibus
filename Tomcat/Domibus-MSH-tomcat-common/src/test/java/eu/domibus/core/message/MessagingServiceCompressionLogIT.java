package eu.domibus.core.message;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Fixes the current business logs written by {@link MessagingServiceImpl} when an outgoing payload is stored.
 * Written before rewriting its "is compressed" check (EDELIVERY-9001).
 */
public class MessagingServiceCompressionLogIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String BLACKLISTED_MIME_TYPE = "image/jpeg";
    private static final byte[] PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    private Logger messagingServiceLogger;
    private ListAppender<ILoggingEvent> messagingServiceLogs;
    private Object originalJmsManager;
    private String messageId;

    @BeforeEach
    public void setUp() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "MessagingServiceCompressionLogIT-" + UUID.randomUUID() + "@domibus.eu";
        startCollectingMessagingServiceLogs();
    }

    @AfterEach
    public void tearDown() {
        messagingServiceLogger.detachAppender(messagingServiceLogs);
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
    }

    @Test
    public void submitMessage_whenPayloadIsCompressed_logsPayloadCompression() throws Exception {
        // given
        uploadPModeWithCompression();

        // when
        submitMessage(XML_MIME_TYPE);

        // then
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    @Test
    public void submitMessage_whenPayloadHasBlacklistedMimeType_logsNoCompression() throws Exception {
        // given
        uploadPModeWithCompression();

        // when
        submitMessage(BLACKLISTED_MIME_TYPE);

        // then
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    @Test
    public void submitMessage_whenLegDoesNotCompressPayloads_logsNoCompression() throws Exception {
        // given
        uploadPModeWithoutCompression();

        // when
        submitMessage(XML_MIME_TYPE);

        // then
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    private void startCollectingMessagingServiceLogs() {
        messagingServiceLogger = (Logger) LoggerFactory.getLogger(MessagingServiceImpl.class);
        messagingServiceLogs = new ListAppender<>();
        messagingServiceLogs.start();
        messagingServiceLogger.addAppender(messagingServiceLogs);
    }

    private long countBusinessLogs(DomibusMessageCode messageCode) {
        return messagingServiceLogs.list.stream()
                .filter(this::isBusinessLog)
                .filter(loggingEvent -> loggingEvent.getFormattedMessage().contains(messageCode.getCode()))
                .count();
    }

    private boolean isBusinessLog(ILoggingEvent loggingEvent) {
        if (loggingEvent.getMarkerList() == null) {
            return false;
        }
        return loggingEvent.getMarkerList().contains(DomibusLogger.BUSINESS_MARKER);
    }

    private void uploadPModeWithCompression() throws Exception {
        uploadPMode(SERVICE_PORT);
    }

    private void uploadPModeWithoutCompression() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        uploadPMode(SERVICE_PORT, toReplace);
    }

    private void submitMessage(String mimeType) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, mimeType));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(PAYLOAD, mimeType));
        submission.addPayload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties);
        messageSubmitter.submit(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private JMSManagerImpl createJmsManagerThatDoesNotSend() {
        return new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                // the message is only stored; sending it is not part of these tests
            }
        };
    }
}
