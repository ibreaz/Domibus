package eu.domibus.core.message;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.PartInfoService;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the business logs about payload compression written when an outgoing payload is stored: by {@link MessagingServiceImpl}
 * for a payload submitted inline and by {@link PartInfoServiceImpl} for an uploaded payload, exactly one log per payload.
 *
 * @author maierga
 * @since 6.0
 */
public class MessagingServiceCompressionLogIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String BLACKLISTED_MIME_TYPE = "image/jpeg";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final byte[] PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    private Logger messagingServiceLogger;
    private Logger partInfoServiceLogger;
    private ListAppender<ILoggingEvent> payloadStorageLogs;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
    private String messageId;

    @BeforeEach
    public void setUp() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "MessagingServiceCompressionLogIT-" + UUID.randomUUID() + "@domibus.eu";
        startCollectingPayloadStorageLogs();
    }

    @AfterEach
    public void tearDown() {
        messagingServiceLogger.detachAppender(payloadStorageLogs);
        partInfoServiceLogger.detachAppender(payloadStorageLogs);
        restoreUserMessageValidatorSpi();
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

    /**
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @Test
    public void storePayloadContent_whenUploadedPayloadIsCompressed_logsPayloadCompression() throws Exception {
        // given
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload(XML_MIME_TYPE);

        // when
        uploadPayload(XML_MIME_TYPE);

        // then
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    /**
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @Test
    public void storePayloadContent_whenUploadedPayloadHasBlacklistedMimeType_logsNoCompression() throws Exception {
        // given
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload(BLACKLISTED_MIME_TYPE);

        // when
        uploadPayload(BLACKLISTED_MIME_TYPE);

        // then
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    /**
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @Test
    public void storePayloadContent_whenLegDoesNotCompressPayloads_logsNoCompression() throws Exception {
        // given
        uploadPModeWithoutCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload(XML_MIME_TYPE);

        // when
        uploadPayload(XML_MIME_TYPE);

        // then
        assertEquals(0, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION));
        assertEquals(1, countBusinessLogs(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION));
    }

    private void startCollectingPayloadStorageLogs() {
        payloadStorageLogs = new ListAppender<>();
        payloadStorageLogs.start();
        messagingServiceLogger = (Logger) LoggerFactory.getLogger(MessagingServiceImpl.class);
        messagingServiceLogger.addAppender(payloadStorageLogs);
        partInfoServiceLogger = (Logger) LoggerFactory.getLogger(PartInfoServiceImpl.class);
        partInfoServiceLogger.addAppender(payloadStorageLogs);
    }

    private void deactivateUserMessageValidatorSpi() {
        Object validatorDelegate = AopTestUtils.getUltimateTargetObject(userMessageValidatorServiceDelegate);
        originalUserMessageValidatorSpi = ReflectionTestUtils.getField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD);
        ReflectionTestUtils.setField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD, null);
    }

    private void restoreUserMessageValidatorSpi() {
        if (originalUserMessageValidatorSpi == null) {
            return;
        }
        Object validatorDelegate = AopTestUtils.getUltimateTargetObject(userMessageValidatorServiceDelegate);
        ReflectionTestUtils.setField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD, originalUserMessageValidatorSpi);
        originalUserMessageValidatorSpi = null;
    }

    private long countBusinessLogs(DomibusMessageCode messageCode) {
        return payloadStorageLogs.list.stream()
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

    private void submitMessageWithPayloadToUpload(String mimeType) throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, mimeType));
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, null, payloadProperties, false, null, null);
        payload.setPayloadSize(-1);
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(payload);
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void uploadPayload(String mimeType) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        partInfoService.storePayloadContent(userMessage, SubmissionUtil.PAYLOAD_ID, new ByteArrayInputStream(PAYLOAD), mimeType, PayloadType.MANUAL_UPLOAD);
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
