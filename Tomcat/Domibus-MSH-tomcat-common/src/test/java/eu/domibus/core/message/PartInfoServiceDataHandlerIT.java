package eu.domibus.core.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.compression.CompressionMimeTypeBlacklist;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the content of {@link PartInfo#getPayloadDatahandler()}, built by {@link PartInfoServiceImpl#loadBinaryData},
 * for sent and received payloads, compressed or not, and the XML validation of uploaded payloads.
 *
 * @author maierga
 * @since 6.0
 */
public class PartInfoServiceDataHandlerIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final String PAYLOAD_CID = "message";
    private static final String SPLIT_AND_JOIN_PMODE = "dataset/pmode/PModeTemplate_split_and_join_retention.xml";
    private static final String SPLIT_AND_JOIN_NEEDS_FILE_SYSTEM_MESSAGE = "SplitAndJoin feature needs payload storage on the file system";
    private static final String NOT_WELL_FORMED_XML_MESSAGE = "is declared as [" + XML_MIME_TYPE + "] but content is not well-formed XML";
    private static final byte[] NOT_WELL_FORMED_XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world".getBytes(StandardCharsets.UTF_8);
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, loaded compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @Autowired
    private UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    @Autowired
    private CompressionMimeTypeBlacklist compressionMimeTypeBlacklist;

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
    private List<String> originalCompressionBlacklist;
    private String messageId;

    static Stream<Arguments> storageAndEncryption() {
        return Stream.of(
                Arguments.of(false, false),
                Arguments.of(false, true),
                Arguments.of(true, false),
                Arguments.of(true, true));
    }

    @BeforeEach
    public void setUp() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalCompressionBlacklist = compressionMimeTypeBlacklist.getEntries();
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "PartInfoServiceDataHandlerIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDown() {
        restoreUserMessageValidatorSpi();
        compressionMimeTypeBlacklist.setEntries(originalCompressionBlacklist);
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    /**
     * The content is gzip, as sent on the wire, whatever the moment of the call.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayloadDatahandler_whenSentPayloadIsCompressed_isGzipAfterLoadingAndAfterExplicitLoad(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessageWithPayload(XML_PAYLOAD);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");
        assertTrue(partInfo.getCompressed(), "precondition: the sent payload is marked as compressed");

        // when
        byte[] contentAfterLoading = readContent(partInfo);
        partInfoService.loadBinaryData(partInfo);
        byte[] contentAfterExplicitLoad = readContent(partInfo);

        // then
        assertArrayEquals(XML_PAYLOAD, decompress(contentAfterLoading));
        assertArrayEquals(XML_PAYLOAD, decompress(contentAfterExplicitLoad));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayloadDatahandler_whenSentOnLegWithoutCompression_isOriginalAfterLoadingAndAfterExplicitLoad(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessageWithPayload(XML_PAYLOAD);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the leg does not compress payloads");

        // when
        byte[] contentAfterLoading = readContent(partInfo);
        partInfoService.loadBinaryData(partInfo);
        byte[] contentAfterExplicitLoad = readContent(partInfo);

        // then
        assertArrayEquals(XML_PAYLOAD, contentAfterLoading);
        assertArrayEquals(XML_PAYLOAD, contentAfterExplicitLoad);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayloadDatahandler_whenReceivedPayloadIsCompressed_isOriginalAfterLoadingAndAfterExplicitLoad(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the CompressionType property is removed on reception");

        // when
        byte[] contentAfterLoading = readContent(partInfo);
        partInfoService.loadBinaryData(partInfo);
        byte[] contentAfterExplicitLoad = readContent(partInfo);

        // then
        assertArrayEquals(XML_PAYLOAD, contentAfterLoading);
        assertArrayEquals(XML_PAYLOAD, contentAfterExplicitLoad);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayloadDatahandler_whenReceivedPayloadIsNotCompressed_isOriginalAfterLoadingAndAfterExplicitLoad(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the received payload has no CompressionType property");

        // when
        byte[] contentAfterLoading = readContent(partInfo);
        partInfoService.loadBinaryData(partInfo);
        byte[] contentAfterExplicitLoad = readContent(partInfo);

        // then
        assertArrayEquals(XML_PAYLOAD, contentAfterLoading);
        assertArrayEquals(XML_PAYLOAD, contentAfterExplicitLoad);
    }

    /**
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void storePayloadContent_whenUploadedXmlIsCompressedOnLeg_storesPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload();

        // when
        uploadPayload(XML_PAYLOAD);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        assertTrue(hasCompressionTypeProperty(partInfo));
        assertArrayEquals(XML_PAYLOAD, decompress(readContent(partInfo)));
    }

    /**
     * The compressed XML is validated on the decompressed content, like an XML that is not compressed.
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void storePayloadContent_whenUploadedXmlIsCompressedOnLegAndNotWellFormed_failsPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload();

        // when
        DomibusPayloadException exception = assertThrows(DomibusPayloadException.class, () -> uploadPayload(NOT_WELL_FORMED_XML_PAYLOAD));

        // then
        assertTrue(exception.getMessage().contains(NOT_WELL_FORMED_XML_MESSAGE), exception.getMessage());
        assertEquals(PayloadProcessingState.FAILED, findPartInfo().getProcessingState());
    }

    /**
     * The XML on the compression blacklist is not compressed on a compressing leg, and it is validated as it is stored.
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void storePayloadContent_whenUploadedXmlIsNotCompressedOnCompressingLeg_storesPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        addToCompressionBlacklist(XML_MIME_TYPE);
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload();

        // when
        uploadPayload(XML_PAYLOAD);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        assertFalse(hasCompressionTypeProperty(partInfo));
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    /**
     * Split and join compresses the whole multipart message, so the payload itself is not compressed.
     * Split and join needs the payloads stored on disk and does not encrypt them, even if payload encryption is active.
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "encryptionActive={0}")
    @ValueSource(booleans = {false, true})
    public void storePayloadContent_whenUploadedXmlIsOnCompressingLegWithSplitAndJoin_storesPayload(boolean encryptionActive) throws Exception {
        // given
        configurePayloadStorage(true, encryptionActive);
        uploadPModeWithCompressionAndSplitAndJoin();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload();

        // when
        uploadPayload(XML_PAYLOAD);

        // then
        PartInfo partInfo = findStoredPartInfo(true, false);
        assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        assertFalse(hasCompressionTypeProperty(partInfo));
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    @Test
    public void submitMessage_whenLegUsesSplitAndJoinAndPayloadsAreStoredInDatabase_isRejected() throws Exception {
        // given
        configurePayloadStorage(false, false);
        uploadPModeWithCompressionAndSplitAndJoin();

        // when
        MessagingProcessingException exception = assertThrows(MessagingProcessingException.class, this::submitMessageWithPayloadToUpload);

        // then
        assertTrue(exception.getMessage().contains(SPLIT_AND_JOIN_NEEDS_FILE_SYSTEM_MESSAGE), exception.getMessage());
    }

    /**
     * A payload in the SOAP body is not compressed.
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void storePayloadContent_whenUploadedXmlIsInBodyOnCompressingLeg_storesPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadInBodyToUpload();

        // when
        uploadPayload(XML_PAYLOAD);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.isInBody(), "precondition: the payload is in the SOAP body");
        assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        assertFalse(hasCompressionTypeProperty(partInfo));
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    private void configurePayloadStorage(boolean storedOnDisk, boolean encrypted) {
        String storageLocation = "";
        if (storedOnDisk) {
            storageLocation = payloadStorageDirectory.toString();
        }
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, storageLocation);
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, encrypted);
        payloadEncryptionService.createPayloadEncryptionKeyIfNotExists(DomainService.DEFAULT_DOMAIN);
    }

    private void addToCompressionBlacklist(String mimeType) {
        List<String> blacklist = new ArrayList<>(originalCompressionBlacklist);
        blacklist.add(mimeType);
        compressionMimeTypeBlacklist.setEntries(blacklist);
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

    private void uploadPModeWithCompression() throws Exception {
        uploadPMode(SERVICE_PORT);
    }

    private void uploadPModeWithoutCompression() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        uploadPMode(SERVICE_PORT, toReplace);
    }

    private void submitMessageWithPayload(byte[] content) throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(content, XML_MIME_TYPE));
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null);
        submitMessage(payload);
    }

    private void uploadPModeWithCompressionAndSplitAndJoin() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"false\"", "compressPayloads=\"true\"");
        uploadPMode(null, SPLIT_AND_JOIN_PMODE, toReplace);
    }

    private void submitMessageWithPayloadToUpload() throws Exception {
        submitPayloadToUpload(false);
    }

    private void submitMessageWithPayloadInBodyToUpload() throws Exception {
        submitPayloadToUpload(true);
    }

    private void submitPayloadToUpload(boolean inBody) throws Exception {
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, null, new ArrayList<>(), inBody, null, null);
        payload.setPayloadSize(-1);
        submitMessage(payload);
    }

    private void submitMessage(Submission.Payload payload) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(payload);
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void uploadPayload(byte[] content) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        partInfoService.storePayloadContent(userMessage, SubmissionUtil.PAYLOAD_ID, new ByteArrayInputStream(content), XML_MIME_TYPE, PayloadType.MANUAL_UPLOAD);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private PartInfo findStoredPartInfo(boolean storedOnDisk, boolean encrypted) {
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        return partInfo;
    }

    private PartInfo findPartInfo() {
        Long messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        return partInfoDao.findPartInfoByUserMessageEntityId(messageEntityId).get(0);
    }

    private void assertStoredAs(PartInfo partInfo, boolean storedOnDisk, boolean encrypted) {
        assertEquals(encrypted, partInfo.isEncrypted(), "precondition: payload encryption");
        if (storedOnDisk) {
            assertTrue(partInfo.getFileName().startsWith(payloadStorageDirectory.toString()), "precondition: payload stored on disk");
            assertNull(partInfo.getBinaryData(), "precondition: payload not stored in the database");
        } else {
            assertNull(partInfo.getFileName(), "precondition: payload not stored on disk");
            assertNotNull(partInfo.getBinaryData(), "precondition: payload stored in the database");
        }
    }

    private boolean hasCompressionTypeProperty(PartInfo partInfo) {
        if (partInfo.getPartProperties() == null) {
            return false;
        }
        return partInfo.getPartProperties().stream()
                .anyMatch(property -> MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getName())
                        && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue()));
    }

    private byte[] readContent(PartInfo partInfo) throws IOException {
        try (InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
            return IOUtils.toByteArray(inputStream);
        }
    }

    private byte[] decompress(byte[] gzipContent) throws IOException {
        try (InputStream inputStream = new GZIPInputStream(new ByteArrayInputStream(gzipContent))) {
            return IOUtils.toByteArray(inputStream);
        }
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
