package eu.domibus.ext.delegate.services.payload;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.PropertyDTO;
import eu.domibus.ext.services.PayloadExtService;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fixes the current contract of {@link PayloadExtService#getPayload} for compressed and uncompressed payloads,
 * on which the REST plugin relies: the datahandler is gzip only when the CompressionType property is present.
 * Written before rewriting the "is compressed" check of the datahandler (EDELIVERY-9001).
 */
public class PayloadExtServiceCompressionIT extends AbstractTomcatTestIT {

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String PAYLOAD_CID = "message";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, read by a plugin compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private PayloadExtService payloadExtService;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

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
    public void setUp() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "PayloadExtServiceCompressionIT-" + UUID.randomUUID() + "@domibus.eu";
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
    public void getPayload_whenSentPayloadIsCompressed_returnsGzipPayloadWithCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessageWithPayload();
        assertStoredAs(findPartInfo(), storedOnDisk, encrypted);

        // when
        PartInfoDTO payload = payloadExtService.getPayload(findMessageEntityId(), PAYLOAD_CID);

        // then
        assertTrue(hasCompressionTypeProperty(payload));
        assertEquals(GZIP_MIME_TYPE, payload.getMime());
        assertArrayEquals(XML_PAYLOAD, decompress(readContent(payload)));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayload_whenSentOnLegWithoutCompression_returnsOriginalPayloadWithoutCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessageWithPayload();
        assertStoredAs(findPartInfo(), storedOnDisk, encrypted);

        // when
        PartInfoDTO payload = payloadExtService.getPayload(findMessageEntityId(), PAYLOAD_CID);

        // then
        assertFalse(hasCompressionTypeProperty(payload));
        assertEquals(XML_MIME_TYPE, payload.getMime());
        assertArrayEquals(XML_PAYLOAD, readContent(payload));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayload_whenReceivedPayloadIsCompressed_returnsOriginalPayloadWithoutCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");

        // when
        PartInfoDTO payload = payloadExtService.getPayload(findMessageEntityId(), PAYLOAD_CID);

        // then
        assertFalse(hasCompressionTypeProperty(payload));
        assertEquals(XML_MIME_TYPE, payload.getMime());
        assertArrayEquals(XML_PAYLOAD, readContent(payload));
    }

    /**
     * Known bug P9: with payload encryption, the MIME type is application/octet-stream,
     * because the decrypting data source reports this type on reception.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void getPayload_whenReceivedPayloadIsNotCompressed_returnsOriginalPayloadWithoutCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");

        // when
        PartInfoDTO payload = payloadExtService.getPayload(findMessageEntityId(), PAYLOAD_CID);

        // then
        assertFalse(hasCompressionTypeProperty(payload));
        assertEquals(receivedUncompressedMimeType(encrypted), payload.getMime());
        assertArrayEquals(XML_PAYLOAD, readContent(payload));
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

    private String receivedUncompressedMimeType(boolean encrypted) {
        if (encrypted) {
            return OCTET_STREAM_MIME_TYPE;
        }
        return XML_MIME_TYPE;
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
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(XML_PAYLOAD, XML_MIME_TYPE));
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null));
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private Long findMessageEntityId() {
        return userMessageDao.findByMessageId(messageId).getEntityId();
    }

    private PartInfo findPartInfo() {
        return partInfoDao.findPartInfoByUserMessageEntityId(findMessageEntityId()).get(0);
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

    private boolean hasCompressionTypeProperty(PartInfoDTO partInfo) {
        if (partInfo.getPartProperties() == null || partInfo.getPartProperties().getProperty() == null) {
            return false;
        }
        for (PropertyDTO property : partInfo.getPartProperties().getProperty()) {
            if (MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getName())
                    && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue())) {
                return true;
            }
        }
        return false;
    }

    private byte[] readContent(PartInfoDTO partInfo) throws IOException {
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
