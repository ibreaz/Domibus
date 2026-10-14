package eu.domibus.core.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fixes the current behavior of the message download as zip (admin UI) for compressed and uncompressed payloads.
 * Written before rewriting the "is compressed" check of {@code UserMessageDefaultService} (EDELIVERY-9001).
 */
public class UserMessageZipDownloadCompressionIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String BLACKLISTED_MIME_TYPE = "image/jpeg";
    private static final String PAYLOAD_CID = "message";
    private static final String MESSAGE_ENTRY = "message.xml";
    private static final String XML_PAYLOAD_ENTRY = "messagePayload.xml";
    private static final String JPEG_PAYLOAD_ENTRY = "messagePayload.jpg";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, compressed or not</hello>".getBytes(StandardCharsets.UTF_8);
    private static final byte[] JPEG_PAYLOAD = "not really a jpeg, but stored as image/jpeg".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private UserMessageDefaultService userMessageDefaultService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private String messageId;

    static Stream<Arguments> storageAndEncryption() {
        return Stream.of(
                Arguments.of(false, false),
                Arguments.of(false, true),
                Arguments.of(true, false),
                Arguments.of(true, true));
    }

    @BeforeEach
    public void setUp() throws Exception {
        uploadPMode(SERVICE_PORT);
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "UserMessageZipDownloadCompressionIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDown() {
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessageAsZip_whenSentPayloadIsCompressed_containsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        submitMessage(XML_MIME_TYPE, XML_PAYLOAD);
        assertTrue(hasCompressionTypeProperty(findStoredPartInfo(storedOnDisk, encrypted)), "precondition: the payload is compressed on the wire");

        // when
        Map<String, byte[]> zipEntries = downloadZip(MSHRole.SENDING);

        // then
        assertZipContainsMessageAndPayload(zipEntries, XML_PAYLOAD_ENTRY, XML_PAYLOAD);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessageAsZip_whenSentPayloadHasBlacklistedMimeType_containsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        submitMessage(BLACKLISTED_MIME_TYPE, JPEG_PAYLOAD);
        assertFalse(hasCompressionTypeProperty(findStoredPartInfo(storedOnDisk, encrypted)), "precondition: the blacklisted MIME type is not compressed");

        // when
        Map<String, byte[]> zipEntries = downloadZip(MSHRole.SENDING);

        // then
        assertZipContainsMessageAndPayload(zipEntries, JPEG_PAYLOAD_ENTRY, JPEG_PAYLOAD);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessageAsZip_whenSentOnLegWithoutCompression_containsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessage(XML_MIME_TYPE, XML_PAYLOAD);
        assertFalse(hasCompressionTypeProperty(findStoredPartInfo(storedOnDisk, encrypted)), "precondition: the leg does not compress payloads");

        // when
        Map<String, byte[]> zipEntries = downloadZip(MSHRole.SENDING);

        // then
        assertZipContainsMessageAndPayload(zipEntries, XML_PAYLOAD_ENTRY, XML_PAYLOAD);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessageAsZip_whenReceivedPayloadIsCompressed_containsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the CompressionType property is removed on reception");

        // when
        Map<String, byte[]> zipEntries = downloadZip(MSHRole.RECEIVING);

        // then
        assertZipContainsMessageAndPayload(zipEntries, XML_PAYLOAD_ENTRY, XML_PAYLOAD);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessageAsZip_whenReceivedPayloadIsNotCompressed_containsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the received payload has no CompressionType property");

        // when
        Map<String, byte[]> zipEntries = downloadZip(MSHRole.RECEIVING);

        // then
        assertZipContainsMessageAndPayload(zipEntries, XML_PAYLOAD_ENTRY, XML_PAYLOAD);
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

    private void uploadPModeWithoutCompression() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        uploadPMode(SERVICE_PORT, toReplace);
    }

    private void submitMessage(String mimeType, byte[] content) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, mimeType));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(content, mimeType));
        submission.addPayload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties);
        messageSubmitter.submit(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private PartInfo findStoredPartInfo(boolean storedOnDisk, boolean encrypted) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        PartInfo partInfo = partInfoDao.findPartInfoByUserMessageEntityId(userMessage.getEntityId()).get(0);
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

    private Map<String, byte[]> downloadZip(MSHRole mshRole) throws Exception {
        byte[] zip = userMessageDefaultService.getMessageWithAttachmentsAsZip(messageId, mshRole);
        return readZipEntries(zip);
    }

    private Map<String, byte[]> readZipEntries(byte[] zip) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zipInputStream = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry = zipInputStream.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), IOUtils.toByteArray(zipInputStream));
                entry = zipInputStream.getNextEntry();
            }
        }
        return entries;
    }

    private void assertZipContainsMessageAndPayload(Map<String, byte[]> zipEntries, String payloadEntry, byte[] expectedPayload) {
        assertEquals(2, zipEntries.size(), "the zip contains the message and one payload, got " + zipEntries.keySet());
        assertTrue(zipEntries.containsKey(MESSAGE_ENTRY));
        assertArrayEquals(expectedPayload, zipEntries.get(payloadEntry));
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
