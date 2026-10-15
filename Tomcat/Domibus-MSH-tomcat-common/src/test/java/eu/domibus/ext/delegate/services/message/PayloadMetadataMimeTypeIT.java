package eu.domibus.ext.delegate.services.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.ext.domain.AttachmentDTO;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import eu.domibus.ext.services.MessageLogExtService;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests the payload MIME type reported without reading the payload content: the attachments of the ext monitoring
 * service and the event sent to the plugin when the asynchronous download of a referenced payload starts.
 *
 * @author maierga
 * @since 6.0
 */
public class PayloadMetadataMimeTypeIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String PAYLOAD_CID = "message";
    private static final String SENDING = "SENDING";
    private static final String RECEIVING = "RECEIVING";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, described by its metadata</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageLogExtService messageLogExtService;

    @Autowired
    private AsyncPayloadDownloadService asyncPayloadDownloadService;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @TempDir
    private Path temporaryDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
    private String messageId;

    @BeforeEach
    public void setUp() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        backendConnectorMock.clear();
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "PayloadMetadataMimeTypeIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDown() {
        restoreUserMessageValidatorSpi();
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "encrypted={0}")
    @ValueSource(booleans = {false, true})
    public void messageLogAttachments_whenSentPayloadIsCompressed_reportGzipMimeType(boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(encrypted);
        uploadPModeWithCompression();
        submitMessageWithPayload();

        // when
        List<String> reportedMimeTypes = findAttachmentMimeTypes(SENDING);

        // then
        assertEquals(List.of(GZIP_MIME_TYPE, GZIP_MIME_TYPE), reportedMimeTypes);
    }

    @ParameterizedTest(name = "encrypted={0}")
    @ValueSource(booleans = {false, true})
    public void messageLogAttachments_whenSentOnLegWithoutCompression_reportOriginalMimeType(boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(encrypted);
        uploadPModeWithoutCompression();
        submitMessageWithPayload();

        // when
        List<String> reportedMimeTypes = findAttachmentMimeTypes(SENDING);

        // then
        assertEquals(List.of(XML_MIME_TYPE, XML_MIME_TYPE), reportedMimeTypes);
    }

    @ParameterizedTest(name = "encrypted={0}")
    @ValueSource(booleans = {false, true})
    public void messageLogAttachments_whenReceivedPayloadIsCompressed_reportOriginalMimeType(boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4_compressed.xml", true);

        // when
        List<String> reportedMimeTypes = findAttachmentMimeTypes(RECEIVING);

        // then
        assertEquals(List.of(XML_MIME_TYPE, XML_MIME_TYPE), reportedMimeTypes);
    }

    /**
     * With payload encryption, the MIME type is application/octet-stream,
     * because the decrypting data source reports this type on reception.
     */
    @ParameterizedTest(name = "encrypted={0}")
    @ValueSource(booleans = {false, true})
    public void messageLogAttachments_whenReceivedPayloadIsNotCompressed_reportStoredMimeType(boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4.xml", false);

        // when
        List<String> reportedMimeTypes = findAttachmentMimeTypes(RECEIVING);

        // then
        String expectedMimeType = receivedUncompressedMimeType(encrypted);
        assertEquals(List.of(expectedMimeType, expectedMimeType), reportedMimeTypes);
    }

    @ParameterizedTest(name = "compressPayloads={0}")
    @ValueSource(booleans = {false, true})
    public void scheduleDownload_whenReferencedPayloadDownloadStarts_notifiesMimeTypeOfPayloadWithoutContent(boolean compressPayloads) throws Exception {
        // given
        configurePayloadStorage(false);
        uploadPMode(compressPayloads);
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToDownload();
        PartInfo partInfo = findPartInfo();
        Path referencedFile = createReferencedFile();

        // when
        asyncPayloadDownloadService.scheduleDownload(messageId, PAYLOAD_CID, partInfo.getUserMessage().getEntityId(), partInfo.getEntityId(),
                referencedFile.toUri().toString(), XML_MIME_TYPE, false);

        // then
        assertNotNull(backendConnectorMock.getPayloadSubmittedEvent(), "the download start is notified");
        assertEquals(XML_MIME_TYPE, backendConnectorMock.getPayloadSubmittedEvent().getMime());
        awaitPayloadStored();
    }

    private List<String> findAttachmentMimeTypes(String mshRole) throws Exception {
        Long messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        MessageLogDTO message = messageLogExtService.getMessage(messageEntityId, List.of(MessageLogExtService.FIELD_PAYLOAD_INFO));
        MessageLogDTO foundMessage = findMessage(mshRole);
        return List.of(findSingleAttachment(message).getMimeType(), findSingleAttachment(foundMessage).getMimeType());
    }

    private MessageLogDTO findMessage(String mshRole) throws Exception {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setMessageId(messageId);
        filter.setMshRole(mshRole);
        filter.setFields(List.of(MessageLogExtService.FIELD_PAYLOAD_INFO));
        MessageLogResultDTO result = messageLogExtService.findMessages(filter);
        assertEquals(1, result.getMessageLogEntries().size(), "precondition: the message is found once");
        return result.getMessageLogEntries().get(0);
    }

    private AttachmentDTO findSingleAttachment(MessageLogDTO message) {
        assertNotNull(message.getAttachments(), "precondition: the attachments are loaded");
        assertEquals(1, message.getAttachments().size(), "precondition: the message has one attachment");
        return message.getAttachments().get(0);
    }

    private void configurePayloadStorage(boolean encrypted) {
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, "");
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, encrypted);
        payloadEncryptionService.createPayloadEncryptionKeyIfNotExists(DomainService.DEFAULT_DOMAIN);
    }

    private String receivedUncompressedMimeType(boolean encrypted) {
        if (encrypted) {
            return OCTET_STREAM_MIME_TYPE;
        }
        return XML_MIME_TYPE;
    }

    private void uploadPMode(boolean compressPayloads) throws Exception {
        if (compressPayloads) {
            uploadPModeWithCompression();
            return;
        }
        uploadPModeWithoutCompression();
    }

    private void uploadPModeWithCompression() throws Exception {
        uploadPMode(SERVICE_PORT);
    }

    private void uploadPModeWithoutCompression() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        uploadPMode(SERVICE_PORT, toReplace);
    }

    private void submitMessageWithPayload() throws Exception {
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(XML_PAYLOAD, XML_MIME_TYPE));
        submitMessage(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, mimeTypeProperty(), false, null, null));
    }

    private void submitMessageWithPayloadToDownload() throws Exception {
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, null, mimeTypeProperty(), false, null, null);
        payload.setPayloadSize(-1);
        submitMessage(payload);
    }

    private Collection<Submission.TypedProperty> mimeTypeProperty() {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        return payloadProperties;
    }

    private void submitMessage(Submission.Payload payload) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(payload);
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private PartInfo findPartInfo() {
        Long messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        return partInfoDao.findPartInfoByUserMessageEntityId(messageEntityId).get(0);
    }

    private Path createReferencedFile() throws Exception {
        Path referencedFile = temporaryDirectory.resolve("referenced-payload.xml");
        Files.write(referencedFile, XML_PAYLOAD);
        return referencedFile;
    }

    private void awaitPayloadStored() {
        await().pollInSameThread().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertEquals(PayloadProcessingState.COMPLETED, findPartInfo().getProcessingState(), "the referenced payload is stored"));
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

    private JMSManagerImpl createJmsManagerThatDoesNotSend() {
        return new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                // the message is only stored; sending it is not part of these tests
            }
        };
    }

    private String valueOrEmpty(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }
}
