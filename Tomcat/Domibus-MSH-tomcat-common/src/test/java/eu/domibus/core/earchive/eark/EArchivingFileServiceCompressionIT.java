package eu.domibus.core.earchive.eark;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.messaging.MessageConstants;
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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the payload exported by {@link EArchivingFileService#getArchivingFiles} for sent and received payloads,
 * compressed or not: file name, MIME type, size and content.
 *
 * @author maierga
 * @since 6.0
 */
public class EArchivingFileServiceCompressionIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final String PAYLOAD_CID = "message";
    private static final String ATTACHMENT_FILE_MARKER = ".attachment";
    private static final String XML_ATTACHMENT_FILE = "message.attachment.xml";
    private static final String GZIP_ATTACHMENT_FILE = "message.attachment.gz";
    private static final String BIN_ATTACHMENT_FILE = "message.attachment.bin";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, archived compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private EArchivingFileService eArchivingFileService;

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

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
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
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "EArchivingFileServiceCompressionIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDown() {
        restoreUserMessageValidatorSpi();
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getArchivingFiles_whenSentPayloadIsCompressedWithMimeType_exportsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessageWithPayload(XML_MIME_TYPE, XML_PAYLOAD);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");
        assertEquals(XML_MIME_TYPE, getMimeTypeProperty(partInfo), "precondition: the payload has the MimeType property");

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(findMessageEntityId());

        // then
        ArchivingFileDTO attachment = getSingleAttachment(archivingFiles, XML_ATTACHMENT_FILE);
        assertEquals(XML_MIME_TYPE, attachment.getMimeType());
        assertEquals(XML_PAYLOAD.length, attachment.getSize());
        assertArrayEquals(XML_PAYLOAD, readContent(attachment));
    }

    /**
     * Known bug P2: the payload is exported as gzip, with the gzip MIME type and extension.
     * This test is updated by the steps 2.6 and 4.3 of the EDELIVERY-9001 plan.
     * The validator SPI mock of the IT context is deactivated because it consumes the uploaded stream (bug P6).
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getArchivingFiles_whenSentPayloadIsCompressedWithoutMimeType_exportsGzipPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload();
        uploadPayload(XML_MIME_TYPE, XML_PAYLOAD);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");
        assertNull(getMimeTypeProperty(partInfo), "precondition: the payload has no MimeType property");

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(findMessageEntityId());

        // then
        ArchivingFileDTO attachment = getSingleAttachment(archivingFiles, GZIP_ATTACHMENT_FILE);
        assertEquals(GZIP_MIME_TYPE, attachment.getMimeType());
        assertEquals(XML_PAYLOAD.length, attachment.getSize());
        assertArrayEquals(XML_PAYLOAD, decompress(readContent(attachment)));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getArchivingFiles_whenSentOnLegWithoutCompression_exportsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessageWithPayload(XML_MIME_TYPE, XML_PAYLOAD);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the leg does not compress payloads");

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(findMessageEntityId());

        // then
        ArchivingFileDTO attachment = getSingleAttachment(archivingFiles, XML_ATTACHMENT_FILE);
        assertEquals(XML_MIME_TYPE, attachment.getMimeType());
        assertEquals(XML_PAYLOAD.length, attachment.getSize());
        assertArrayEquals(XML_PAYLOAD, readContent(attachment));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getArchivingFiles_whenReceivedPayloadIsCompressed_exportsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the CompressionType property is removed on reception");

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(findMessageEntityId());

        // then
        ArchivingFileDTO attachment = getSingleAttachment(archivingFiles, XML_ATTACHMENT_FILE);
        assertEquals(XML_MIME_TYPE, attachment.getMimeType());
        assertEquals(XML_PAYLOAD.length, attachment.getSize());
        assertArrayEquals(XML_PAYLOAD, readContent(attachment));
    }

    /**
     * Known bug P9: with payload encryption, the payload is exported with the application/octet-stream MIME type
     * and the .bin extension, because the decrypting data source reports this type on reception.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getArchivingFiles_whenReceivedPayloadIsNotCompressed_exportsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the received payload has no CompressionType property");

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(findMessageEntityId());

        // then
        ArchivingFileDTO attachment = getSingleAttachment(archivingFiles, receivedUncompressedAttachmentFile(encrypted));
        assertEquals(receivedUncompressedMimeType(encrypted), attachment.getMimeType());
        assertEquals(XML_PAYLOAD.length, attachment.getSize());
        assertArrayEquals(XML_PAYLOAD, readContent(attachment));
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

    private String receivedUncompressedAttachmentFile(boolean encrypted) {
        if (encrypted) {
            return BIN_ATTACHMENT_FILE;
        }
        return XML_ATTACHMENT_FILE;
    }

    private String receivedUncompressedMimeType(boolean encrypted) {
        if (encrypted) {
            return OCTET_STREAM_MIME_TYPE;
        }
        return XML_MIME_TYPE;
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

    private void submitMessageWithPayload(String mimeType, byte[] content) throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, mimeType));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(content, mimeType));
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null);
        submitMessage(payload);
    }

    private void submitMessageWithPayloadToUpload() throws Exception {
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, null, new ArrayList<>(), false, null, null);
        payload.setPayloadSize(-1);
        submitMessage(payload);
    }

    private void submitMessage(Submission.Payload payload) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(payload);
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void uploadPayload(String mimeType, byte[] content) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        partInfoService.storePayloadContent(userMessage, SubmissionUtil.PAYLOAD_ID, new ByteArrayInputStream(content), mimeType, PayloadType.MANUAL_UPLOAD);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private Long findMessageEntityId() {
        return userMessageDao.findByMessageId(messageId).getEntityId();
    }

    private PartInfo findStoredPartInfo(boolean storedOnDisk, boolean encrypted) {
        PartInfo partInfo = partInfoDao.findPartInfoByUserMessageEntityId(findMessageEntityId()).get(0);
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        return partInfo;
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

    private String getMimeTypeProperty(PartInfo partInfo) {
        if (partInfo.getPartProperties() == null) {
            return null;
        }
        return partInfo.getPartProperties().stream()
                .filter(property -> MIME_TYPE_PROPERTY.equals(property.getName()))
                .map(property -> property.getValue())
                .findFirst()
                .orElse(null);
    }

    private ArchivingFileDTO getSingleAttachment(Map<String, ArchivingFileDTO> archivingFiles, String expectedFileName) {
        List<String> attachmentFileNames = archivingFiles.keySet().stream()
                .filter(fileName -> fileName.contains(ATTACHMENT_FILE_MARKER))
                .collect(Collectors.toList());
        assertEquals(List.of(expectedFileName), attachmentFileNames);
        return archivingFiles.get(expectedFileName);
    }

    private byte[] readContent(ArchivingFileDTO archivingFile) throws IOException {
        try (InputStream inputStream = archivingFile.getInputStream()) {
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
