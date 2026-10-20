package eu.domibus.core.plugin.handler;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.xml.soap.SOAPMessage;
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
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the payload given to a plugin by {@link MessageRetriever#downloadMessage} for received payloads,
 * compressed or not: content, datahandler MIME type and part properties.
 *
 * @author maierga
 * @since 6.0
 */
public class MessageRetrieverCompressionIT extends AbstractTomcatTestIT {

    private static final String EBMS_NAMESPACE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String PROPERTY_ELEMENT = "Property";
    private static final String NAME_ATTRIBUTE = "name";
    private static final String LOWER_CASE_COMPRESSION_PROPERTY = "compressiontype";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String PAYLOAD_CID = "message";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, downloaded by a plugin</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageRetriever messageRetriever;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @Autowired
    private MSHWebservice mshWebservice;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private SoapMessageSecurityUtil soapMessageSecurityUtil;

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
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
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        messageId = "MessageRetrieverCompressionIT-" + UUID.randomUUID() + "@domibus.eu";
        uploadPMode(SERVICE_PORT);
    }

    @AfterEach
    public void tearDown() {
        itTestsService.deleteAllMessages(messageId);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessage_whenReceivedPayloadIsCompressed_returnsOriginalPayloadWithOriginalMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");

        // when
        Submission submission = messageRetriever.downloadMessage(findMessageEntityId(), false);

        // then
        Submission.Payload payload = findPayload(submission);
        assertFalse(hasCompressionTypeProperty(payload));
        assertEquals(XML_MIME_TYPE, payload.getPayloadDatahandler().getContentType());
        assertArrayEquals(XML_PAYLOAD, readContent(payload));
    }

    /**
     * With payload encryption, the datahandler MIME type is application/octet-stream,
     * because the decrypting data source reports this type on reception.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessage_whenReceivedPayloadIsNotCompressed_returnsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");

        // when
        Submission submission = messageRetriever.downloadMessage(findMessageEntityId(), false);

        // then
        Submission.Payload payload = findPayload(submission);
        assertFalse(hasCompressionTypeProperty(payload));
        assertEquals(receivedUncompressedMimeType(encrypted), payload.getPayloadDatahandler().getContentType());
        assertArrayEquals(XML_PAYLOAD, readContent(payload));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadMessage_whenReceivedCompressionTypeNameHasOtherCase_returnsOriginalPayloadWithOriginalMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        receiveCompressedMessageWithCompressionTypeName(LOWER_CASE_COMPRESSION_PROPERTY);
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");

        // when
        Submission submission = messageRetriever.downloadMessage(findMessageEntityId(), false);

        // then
        Submission.Payload payload = findPayload(submission);
        assertFalse(hasPayloadProperty(payload, LOWER_CASE_COMPRESSION_PROPERTY, MessageConstants.COMPRESSION_PROPERTY_VALUE));
        assertEquals(XML_MIME_TYPE, payload.getPayloadDatahandler().getContentType());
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

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
    }

    private void receiveCompressedMessageWithCompressionTypeName(String compressionTypeName) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage("SOAPMessage4_compressed.xml", messageId, attachments, true);
        renamePartProperty(soapMessage, MessageConstants.COMPRESSION_PROPERTY_KEY, compressionTypeName);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);
        mshWebservice.invoke(soapMessage);
    }

    private void renamePartProperty(SOAPMessage soapMessage, String propertyName, String newPropertyName) {
        NodeList properties = soapMessage.getSOAPPart().getElementsByTagNameNS(EBMS_NAMESPACE, PROPERTY_ELEMENT);
        for (int index = 0; index < properties.getLength(); index++) {
            Element property = (Element) properties.item(index);
            if (propertyName.equals(property.getAttribute(NAME_ATTRIBUTE))) {
                property.setAttribute(NAME_ATTRIBUTE, newPropertyName);
                return;
            }
        }
        throw new IllegalStateException("Part property [" + propertyName + "] not found in the dataset");
    }

    private Long findMessageEntityId() {
        return userMessageDao.findByMessageId(messageId).getEntityId();
    }

    private PartInfo findPartInfo() {
        return partInfoDao.findPartInfoByUserMessageEntityId(findMessageEntityId()).get(0);
    }

    private Submission.Payload findPayload(Submission submission) {
        assertEquals(1, submission.getPayloads().size(), "precondition: the message has one payload");
        return submission.getPayloads().iterator().next();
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

    private boolean hasCompressionTypeProperty(Submission.Payload payload) {
        return hasPayloadProperty(payload, MessageConstants.COMPRESSION_PROPERTY_KEY, MessageConstants.COMPRESSION_PROPERTY_VALUE);
    }

    private boolean hasPayloadProperty(Submission.Payload payload, String key, String value) {
        for (Submission.TypedProperty property : payload.getPayloadProperties()) {
            if (key.equals(property.getKey()) && value.equals(property.getValue())) {
                return true;
            }
        }
        return false;
    }

    private byte[] readContent(Submission.Payload payload) throws IOException {
        try (InputStream inputStream = payload.getPayloadDatahandler().getInputStream()) {
            return IOUtils.toByteArray(inputStream);
        }
    }

    private String valueOrEmpty(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }
}
