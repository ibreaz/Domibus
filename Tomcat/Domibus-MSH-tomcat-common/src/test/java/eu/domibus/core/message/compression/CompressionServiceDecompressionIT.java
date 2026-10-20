package eu.domibus.core.message.compression;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.xml.soap.SOAPElement;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.WebServiceException;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the handling of received payloads, compressed or not, by {@link CompressionService#handleDecompression}.
 *
 * @author maierga
 * @since 6.0
 */
public class CompressionServiceDecompressionIT extends AbstractTomcatTestIT {

    private static final String EBMS_NAMESPACE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String PART_INFO_ELEMENT = "PartInfo";
    private static final String PROPERTY_ELEMENT = "Property";
    private static final String HREF_ATTRIBUTE = "href";
    private static final String NAME_ATTRIBUTE = "name";
    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String LOWER_CASE_COMPRESSION_PROPERTY = "compressiontype";
    private static final String PAYLOAD_CID = "message";
    private static final String PAYLOAD_HREF = "cid:" + PAYLOAD_CID;
    private static final String COMPRESSED_DATASET = "SOAPMessage4_compressed.xml";
    private static final String UNCOMPRESSED_DATASET = "SOAPMessage4.xml";
    private static final String BODY_ELEMENT = "hello";
    private static final String BODY_TEXT = "world, in the soap body";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, received compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MSHWebservice mshWebservice;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private SoapMessageSecurityUtil soapMessageSecurityUtil;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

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
        messageId = "CompressionServiceDecompressionIT-" + UUID.randomUUID() + "@domibus.eu";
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
    public void handleDecompression_whenPayloadHasCompressionTypeAndMimeType_marksPayloadAsCompressedAndRemovesCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        SOAPMessage soapMessage = createSoapMessageWithAttachment(COMPRESSED_DATASET, SoapSampleUtil.compress(XML_PAYLOAD));

        // when
        receive(soapMessage);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed());
        assertFalse(hasCompressionTypeProperty(partInfo));
        assertEquals(XML_MIME_TYPE, getMimeTypeProperty(partInfo));
        assertFalse(partInfo.isInBody());
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void handleDecompression_whenPayloadHasNoCompressionType_leavesPayloadUnchanged(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        SOAPMessage soapMessage = createSoapMessageWithAttachment(UNCOMPRESSED_DATASET, XML_PAYLOAD);

        // when
        receive(soapMessage);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed());
        assertFalse(hasCompressionTypeProperty(partInfo));
        assertEquals(XML_MIME_TYPE, getMimeTypeProperty(partInfo));
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void handleDecompression_whenCompressionTypeNameHasOtherCase_marksPayloadAsCompressedAndRemovesProperty(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        SOAPMessage soapMessage = createSoapMessageWithAttachment(COMPRESSED_DATASET, SoapSampleUtil.compress(XML_PAYLOAD));
        renamePartProperty(soapMessage, MessageConstants.COMPRESSION_PROPERTY_KEY, LOWER_CASE_COMPRESSION_PROPERTY);

        // when
        receive(soapMessage);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed());
        assertFalse(hasPartProperty(partInfo, LOWER_CASE_COMPRESSION_PROPERTY, MessageConstants.COMPRESSION_PROPERTY_VALUE));
        assertEquals(XML_MIME_TYPE, getMimeTypeProperty(partInfo));
        assertEquals(XML_MIME_TYPE, partInfo.getPayloadDatahandler().getContentType());
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo));
    }

    @Test
    public void handleDecompression_whenPayloadHasCompressionTypeWithoutMimeType_rejectsMessageWithEbms0303() throws Exception {
        // given
        SOAPMessage soapMessage = createSoapMessageWithAttachment(COMPRESSED_DATASET, SoapSampleUtil.compress(XML_PAYLOAD));
        removePartProperty(soapMessage, MIME_TYPE_PROPERTY);

        // when
        WebServiceException exception = assertThrows(WebServiceException.class, () -> receive(soapMessage));

        // then
        EbMS3Exception ebMS3Exception = assertInstanceOf(EbMS3Exception.class, exception.getCause());
        assertEquals("EBMS:0303", ebMS3Exception.getErrorCode());
        assertTrue(ebMS3Exception.getMessage().contains("No mime type found for payload with cid:" + PAYLOAD_HREF), ebMS3Exception.getMessage());
        assertNull(userMessageDao.findByMessageId(messageId));
    }

    /**
     * The payload in the soap body is not decompressed and keeps its CompressionType property.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void handleDecompression_whenPayloadWithCompressionTypeIsInBody_ignoresPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        SOAPMessage soapMessage = createSoapMessageWithPayloadInBody();

        // when
        receive(soapMessage);

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.isInBody());
        assertFalse(partInfo.getCompressed());
        assertTrue(hasCompressionTypeProperty(partInfo));
        String content = new String(readContent(partInfo), StandardCharsets.UTF_8);
        assertTrue(content.contains("<" + BODY_ELEMENT), content);
        assertTrue(content.contains(BODY_TEXT), content);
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

    private SOAPMessage createSoapMessageWithAttachment(String dataset, byte[] attachmentContent) throws SOAPException {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(attachmentContent, PAYLOAD_CID));
        return soapSampleUtil.createSOAPMessage(dataset, messageId, attachments, false);
    }

    private SOAPMessage createSoapMessageWithPayloadInBody() throws SOAPException {
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(COMPRESSED_DATASET, messageId, new ArrayList<>(), false);
        getPartInfoElement(soapMessage).removeAttribute(HREF_ATTRIBUTE);
        SOAPElement bodyElement = soapMessage.getSOAPBody().addChildElement(BODY_ELEMENT);
        bodyElement.addTextNode(BODY_TEXT);
        return soapMessage;
    }

    private void removePartProperty(SOAPMessage soapMessage, String propertyName) {
        Element property = findPartPropertyElement(soapMessage, propertyName);
        property.getParentNode().removeChild(property);
    }

    private void renamePartProperty(SOAPMessage soapMessage, String propertyName, String newPropertyName) {
        findPartPropertyElement(soapMessage, propertyName).setAttribute(NAME_ATTRIBUTE, newPropertyName);
    }

    private Element findPartPropertyElement(SOAPMessage soapMessage, String propertyName) {
        NodeList properties = getPartInfoElement(soapMessage).getElementsByTagNameNS(EBMS_NAMESPACE, PROPERTY_ELEMENT);
        for (int index = 0; index < properties.getLength(); index++) {
            Element property = (Element) properties.item(index);
            if (propertyName.equals(property.getAttribute(NAME_ATTRIBUTE))) {
                return property;
            }
        }
        throw new IllegalStateException("Part property [" + propertyName + "] not found in the dataset");
    }

    private Element getPartInfoElement(SOAPMessage soapMessage) {
        NodeList partInfos = soapMessage.getSOAPPart().getElementsByTagNameNS(EBMS_NAMESPACE, PART_INFO_ELEMENT);
        assertEquals(1, partInfos.getLength(), "precondition: the dataset has a single PartInfo");
        return (Element) partInfos.item(0);
    }

    private void receive(SOAPMessage soapMessage) throws SOAPException {
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);
        mshWebservice.invoke(soapMessage);
    }

    private PartInfo findStoredPartInfo(boolean storedOnDisk, boolean encrypted) {
        Long messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        PartInfo partInfo = partInfoService.findPartInfo(messageEntityId).get(0);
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
        return hasPartProperty(partInfo, MessageConstants.COMPRESSION_PROPERTY_KEY, MessageConstants.COMPRESSION_PROPERTY_VALUE);
    }

    private boolean hasPartProperty(PartInfo partInfo, String name, String value) {
        if (partInfo.getPartProperties() == null) {
            return false;
        }
        return partInfo.getPartProperties().stream()
                .anyMatch(property -> name.equals(property.getName()) && value.equals(property.getValue()));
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

    private byte[] readContent(PartInfo partInfo) throws IOException {
        try (InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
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
