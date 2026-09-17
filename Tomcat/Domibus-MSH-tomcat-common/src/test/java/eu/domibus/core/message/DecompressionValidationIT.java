package eu.domibus.core.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.ebms3.receiver.interceptor.SOAPMessageBuilderInterceptor;
import eu.domibus.core.ebms3.ws.attachment.AttachmentCleanupService;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.soap.*;
import jakarta.xml.ws.WebServiceException;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.attachment.AttachmentDataSource;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.io.CachedOutputStream;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Iterator;
import java.util.Random;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Integration test reproducing EDELIVERY-17264:
 * When domibus.payload.decompression.validation.active is true, file-backed CXF AttachmentDataSources
 * delete their temp file upon stream closure in validateDecompression, causing EOFException on duplicate read
 * or persistence failure.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DecompressionValidationIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DecompressionValidationIT.class);

    @Autowired
    protected MSHWebservice mshWebserviceTest;

    @Autowired
    protected MessageUtil messageUtil;

    @Autowired
    protected SoapMessageSecurityUtil soapMessageSecurityUtil;

    @Autowired
    protected SoapSampleUtil soapSampleUtil;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected CompressionService compressionService;

    @Autowired
    protected BackendConnectorProvider backendConnectorProvider;

    @Autowired
    protected UserMessageDao userMessageDao;

    @Autowired
    protected UserMessageLogDao userMessageLogDao;

    @BeforeEach
    public void before() throws Exception {
        uploadPMode();
        // Lower CXF threshold to force caching to a disk temp file for attachment testing
        CachedOutputStream.setDefaultThreshold(1024);
    }

    @AfterEach
    public void after() {
        CachedOutputStream.setDefaultThreshold(-1);
    }

    @Autowired
    protected AttachmentCleanupService attachmentCleanupService;

    /**
     * Direct test on CompressionService.validateDecompression:
     * When using a file-backed AttachmentDataSource with hold enabled (via SOAPMessageBuilderInterceptor),
     * validateDecompression streams through the attachment to validate decompression without premature temp file
     * deletion, and the attachment remains readable for subsequent message persistence.
     */
    @Test
    public void testValidateDecompression_AttachmentPayloadRemainsReadableAfterValidation() throws Exception {
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, "true");

        byte[] payload = new byte[200 * 1024];
        new Random(42).nextBytes(payload);
        AttachmentDataSource ads = createCachedAttachmentDataSource(payload, "application/pdf");

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment");
        partInfo.setPayloadDatahandler(new DataHandler(ads));

        compressionService.validateDecompression("testMessageId", partInfo, "application/pdf");

        // Verify the attachment is still readable and intact after validateDecompression
        try (InputStream is = partInfo.getPayloadDatahandler().getInputStream()) {
            byte[] readBytes = IOUtils.toByteArray(is);
            byte[] decompressed = decompress(readBytes);
            assertArrayEquals(payload, decompressed, "Payload must remain intact and readable after decompression validation");
        }
    }

    /**
     * Negative test for validateDecompression:
     * When the attachment payload contains corrupt/non-gzip data, validateDecompression
     * must throw EbMS3Exception with error code EBMS:0303.
     */
    @Test
    public void testValidateDecompression_CorruptPayload_ThrowsDecompressionException() {
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, "true");

        byte[] corruptPayload = new byte[1024];
        new Random(42).nextBytes(corruptPayload);
        AttachmentDataSource ads = new AttachmentDataSource("application/pdf", new ByteArrayInputStream(corruptPayload));
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        try {
            ads.hold(soapMessage);
        } catch (IOException e) {
            fail("Failed to hold AttachmentDataSource", e);
        }

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment");
        partInfo.setPayloadDatahandler(new DataHandler(ads));

        EbMS3Exception ex = assertThrows(EbMS3Exception.class, () ->
                compressionService.validateDecompression("testMessageId", partInfo, "application/pdf")
        );
        assertEquals("EBMS:0303", ex.getErrorCode());
        assertTrue(ex.getMessage().contains("Decompression exception"));
    }

    /**
     * Verifies that SOAPMessageBuilderInterceptor invokes ads.hold(soapMessage),
     * enabling multiple reads across the request lifecycle without premature file deletion.
     */
    @Test
    public void testSoapMessageBuilderInterceptor_HoldsCachedAttachmentDataSource() throws Exception {
        SOAPMessageBuilderInterceptor interceptor = new SOAPMessageBuilderInterceptor();
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        MessageFactory messageFactory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage saajMessage = messageFactory.createMessage();
        soapMessage.setContent(SOAPMessage.class, saajMessage);

        byte[] payload = new byte[200 * 1024];
        new Random(42).nextBytes(payload);
        AttachmentDataSource ads = new AttachmentDataSource("application/pdf", new ByteArrayInputStream(SoapSampleUtil.compress(payload)));
        org.apache.cxf.message.Attachment attachment = new org.apache.cxf.attachment.AttachmentImpl("cid:attachment", new DataHandler(ads));
        soapMessage.setAttachments(java.util.Collections.singletonList(attachment));

        interceptor.handleMessage(soapMessage);

        assertEquals(1, saajMessage.countAttachments());
        AttachmentPart ap = (AttachmentPart) saajMessage.getAttachments().next();
        DataSource ds = ap.getDataHandler().getDataSource();
        assertTrue(ds instanceof AttachmentDataSource);

        File tempFile = getBackingTempFile((AttachmentDataSource) ds);
        assertNotNull(tempFile, "Backing temp file must exist for held AttachmentDataSource");
        assertTrue(tempFile.exists(), "Backing temp file must physically exist on disk");

        // First read and close
        try (InputStream is = ds.getInputStream()) {
            assertNotNull(is);
            int firstByte = is.read();
            assertTrue(firstByte != -1);
        }
        assertTrue(tempFile.exists(), "Backing temp file must still exist on disk after first stream closure");

        // Second read - file is NOT deleted because hold is active
        try (InputStream is = ds.getInputStream()) {
            byte[] readBytes = IOUtils.toByteArray(is);
            byte[] decompressed = decompress(readBytes);
            assertArrayEquals(payload, decompressed);
        }
        assertTrue(tempFile.exists(), "Backing temp file must still exist on disk after second stream closure");
    }

    /**
     * Verifies that AttachmentCleanupService releases and physically deletes temporary files backing AttachmentDataSource
     * after multiple stream reads have occurred during message processing.
     */
    @Test
    public void testAttachmentCleanupService_ReleasesAndDeletesCachedAttachment() throws Exception {
        byte[] payload = new byte[200 * 1024];
        new Random(42).nextBytes(payload);
        AttachmentDataSource ads = createCachedAttachmentDataSource(payload, "application/pdf");

        File tempFile = getBackingTempFile(ads);
        assertNotNull(tempFile, "CachedOutputStream must have created a temporary file on disk for 200KB payload");
        assertTrue(tempFile.exists(), "Backing temp file must exist on disk before cleanup");

        MessageFactory messageFactory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage message = messageFactory.createMessage();
        AttachmentPart ap = message.createAttachmentPart(new DataHandler(ads));
        ap.setContentId("cid:attachment");
        message.addAttachmentPart(ap);

        // Multiple reads before cleanup: file must remain on disk while hold is active
        try (InputStream is = ads.getInputStream()) {
            assertNotNull(is);
            assertTrue(is.read() != -1);
        }
        assertTrue(tempFile.exists(), "Backing temp file must remain on disk after first stream read while hold is active");

        try (InputStream is = ads.getInputStream()) {
            assertNotNull(is);
            assertTrue(is.read() != -1);
        }
        assertTrue(tempFile.exists(), "Backing temp file must remain on disk after second stream read while hold is active");

        // Cleanup releases the hold and closes the stream, which triggers CXF file deletion
        attachmentCleanupService.cleanAttachments(message);

        // After release and close, cached temp file is physically deleted from disk
        assertFalse(tempFile.exists(), "Backing temp file must be physically deleted from disk after release and cleanup");
    }

    /**
     * Verifies that AttachmentCleanupService.cleanAttachments(Collection<Attachment>) (invoked by AttachmentCleanupInterceptor
     * in CXF ending and fault phases) releases hold and physically deletes temporary files from disk.
     */
    @Test
    public void testAttachmentCleanupService_CleanRequestAttachmentCollection_DeletesBackingTempFile() throws Exception {
        byte[] payload = new byte[200 * 1024];
        new Random(42).nextBytes(payload);
        AttachmentDataSource ads = createCachedAttachmentDataSource(payload, "application/pdf");

        File tempFile = getBackingTempFile(ads);
        assertNotNull(tempFile, "CachedOutputStream must have created a temporary file on disk");
        assertTrue(tempFile.exists(), "Backing temp file must exist on disk before cleanup");

        org.apache.cxf.message.Attachment cxfAttachment = new org.apache.cxf.attachment.AttachmentImpl("cid:attachment", new DataHandler(ads));
        attachmentCleanupService.cleanAttachments(Collections.singletonList(cxfAttachment));

        assertFalse(tempFile.exists(), "Backing temp file must be physically deleted from disk after cleanRequestAttachment");
    }

    /**
     * Verifies that AttachmentCleanupService handles non-AttachmentDataSource (e.g. ByteArrayDataSource / FileDataSource
     * used for outbound messages and standard plugins) safely without errors.
     */
    @Test
    public void testAttachmentCleanupService_NonCxfDataSource_HandledSafely() throws Exception {
        byte[] payload = "<hello>world</hello>".getBytes(StandardCharsets.UTF_8);
        ByteArrayDataSource bads = new ByteArrayDataSource(payload, "text/xml");

        MessageFactory messageFactory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage message = messageFactory.createMessage();
        AttachmentPart ap = message.createAttachmentPart(new DataHandler(bads));
        ap.setContentId("cid:message");
        message.addAttachmentPart(ap);

        assertDoesNotThrow(() -> attachmentCleanupService.cleanAttachments(message));

        org.apache.cxf.message.Attachment cxfAttachment = new org.apache.cxf.attachment.AttachmentImpl("cid:message", new DataHandler(bads));
        assertDoesNotThrow(() -> attachmentCleanupService.cleanAttachments(Collections.singletonList(cxfAttachment)));
    }

    /**
     * End-to-end MSHWebservice invocation test:
     * When decompression validation is active, an incoming AS4 message with a compressed file-backed attachment
     * must be accepted, verified, and return a Receipt signal (not EBMS:0303 DecompressionFailure).
     */
    @Test
    public void testMshWebservice_DecompressionValidation_ReproduceIssue() throws Exception {
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, "true");

        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String messageId = UUID.randomUUID() + "@domibus.eu";
        SOAPMessage soapMessage = createSoapMessageWithAttachments(messageId);
        File tempFile = getAttachmentTempFile(soapMessage, "cid:attachment");
        assertNotNull(tempFile, "Cached temp file must exist for cid:attachment before message processing");
        assertTrue(tempFile.exists(), "Backing temp file must physically exist on disk before message processing");

        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        SOAPMessage soapResponse = mshWebserviceTest.invoke(soapMessage);

        // After successful processing, IncomingUserMessageHandler cleans attachments, releasing and deleting the file
        assertFalse(tempFile.exists(), "Backing temp file must be physically deleted from disk after message processing");

        final Ebms3Messaging ebms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(ebms3Messaging, "Response must contain Ebms3Messaging");
        final Ebms3SignalMessage signalMessage = ebms3Messaging.getSignalMessage();
        assertNotNull(signalMessage, "Response must contain SignalMessage");

        // When the bug is present: signalMessage.getError() is non-null with EBMS:0303, and receipt is null
        // When fixed: receipt is present, error is null, and userMessage is persisted
        assertTrue(signalMessage.getError().isEmpty(), "Message should not result in decompression error");
        assertNotNull(signalMessage.getReceipt(), "Message should be accepted with a Receipt");

        final UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        assertNotNull(userMessage, "User message should be persisted");

        final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
        assertNotNull(userMessageLog, "User message log should be persisted");
        assertEquals(MessageStatus.RECEIVED, userMessageLog.getMessageStatus());

        itTestsService.deleteAllMessages(messageId);
    }

    /**
     * End-to-end MSHWebservice test when validation is disabled:
     * Verifies that the same message succeeds when domibus.payload.decompression.validation.active=false,
     * and that backing temp files are cleaned up after processing.
     */
    @Test
    public void testMshWebservice_DecompressionValidationDisabled_Success() throws Exception {
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, "false");

        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String messageId = UUID.randomUUID() + "@domibus.eu";
        SOAPMessage soapMessage = createSoapMessageWithAttachments(messageId);
        File tempFile = getAttachmentTempFile(soapMessage, "cid:attachment");
        assertNotNull(tempFile, "Cached temp file must exist for cid:attachment before message processing");
        assertTrue(tempFile.exists(), "Backing temp file must physically exist on disk before message processing");

        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        SOAPMessage soapResponse = mshWebserviceTest.invoke(soapMessage);

        assertFalse(tempFile.exists(), "Backing temp file must be physically deleted from disk after message processing");

        final Ebms3Messaging ebms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(ebms3Messaging, "Response must contain Ebms3Messaging");
        final Ebms3SignalMessage signalMessage = ebms3Messaging.getSignalMessage();
        assertNotNull(signalMessage, "Response must contain SignalMessage");
        assertNotNull(signalMessage.getReceipt(), "Message should be accepted with a Receipt when validation is disabled");

        itTestsService.deleteAllMessages(messageId);
    }

    /**
     * End-to-end negative test:
     * When decompression validation is active and an incoming AS4 message contains a corrupted compressed attachment,
     * the message must be rejected with an EBMS:0303 error signal and NO receipt.
     */
    @Test
    public void testMshWebservice_DecompressionValidation_CorruptPayload_ThrowsEbms0303() throws Exception {
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, "true");

        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String messageId = UUID.randomUUID() + "@domibus.eu";
        SOAPMessage soapMessage = createSoapMessageWithCorruptAttachment(messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        WebServiceException ex = assertThrows(WebServiceException.class, () ->
                mshWebserviceTest.invoke(soapMessage)
        );
        assertTrue(ex.getCause() instanceof EbMS3Exception, "Cause must be EbMS3Exception");
        EbMS3Exception ebms3Exception = (EbMS3Exception) ex.getCause();
        assertEquals("EBMS:0303", ebms3Exception.getErrorCode(), "Error code must be EBMS:0303");
        assertTrue(ebms3Exception.getMessage().contains("Decompression exception"));

        itTestsService.deleteAllMessages(messageId);
    }

    protected SOAPMessage createSoapMessageWithCorruptAttachment(String messageId) throws Exception {
        MessageFactory factory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage message = factory.createMessage();

        DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
        dbFactory.setNamespaceAware(true);
        DocumentBuilder builder = dbFactory.newDocumentBuilder();

        String datasetPath = "dataset/as4/SOAPMessage4_compressed.xml";
        String datasetString = IOUtils.toString(getClass().getClassLoader().getResourceAsStream(datasetPath), StandardCharsets.UTF_8);
        datasetString = StringUtils.replace(datasetString, "MESSAGE_ID", messageId);

        String attachmentPartInfo = "<eb:PartInfo href=\"cid:attachment\">" +
                "<eb:PartProperties>" +
                "<eb:Property name=\"MimeType\">application/pdf</eb:Property>" +
                "<eb:Property name=\"CompressionType\">application/gzip</eb:Property>" +
                "</eb:PartProperties>" +
                "</eb:PartInfo>";
        datasetString = datasetString.replace("</eb:PayloadInfo>", attachmentPartInfo + "</eb:PayloadInfo>");

        Document document = builder.parse(new ByteArrayInputStream(datasetString.getBytes(StandardCharsets.UTF_8)));
        DOMSource domSource = new DOMSource(document);
        SOAPPart soapPart = message.getSOAPPart();
        soapPart.setContent(domSource);

        byte[] xmlBytes = "<hello>world</hello>".getBytes(StandardCharsets.UTF_8);
        AttachmentPart ap1 = message.createAttachmentPart();
        ap1.setDataHandler(new DataHandler(new ByteArrayDataSource(SoapSampleUtil.compress(xmlBytes), "text/xml")));
        ap1.setContentId("cid:message");
        message.addAttachmentPart(ap1);

        // Attachment 2: random non-gzip bytes
        byte[] corruptBytes = new byte[1024];
        new Random(42).nextBytes(corruptBytes);
        AttachmentDataSource ads = new AttachmentDataSource("application/pdf", new ByteArrayInputStream(corruptBytes));
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        ads.hold(soapMessage);
        AttachmentPart ap2 = message.createAttachmentPart();
        ap2.setDataHandler(new DataHandler(ads));
        ap2.setContentId("cid:attachment");
        message.addAttachmentPart(ap2);

        String pModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc4Action", "", "pushTestcase1tc4Action");
        message.setProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKey);
        message.setProperty(DomainContextProvider.HEADER_DOMIBUS_DOMAIN, DomainService.DEFAULT_DOMAIN.getCode());

        return message;
    }

    protected AttachmentDataSource createCachedAttachmentDataSource(byte[] data, String mimeType) throws IOException {
        byte[] compressed = SoapSampleUtil.compress(data);
        AttachmentDataSource ads = new AttachmentDataSource(mimeType, new ByteArrayInputStream(compressed));
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        ads.hold(soapMessage);
        return ads;
    }

    protected byte[] decompress(final byte[] input) throws IOException {
        try (GZIPInputStream gzipper = new GZIPInputStream(new ByteArrayInputStream(input));
             ByteArrayOutputStream bout = new ByteArrayOutputStream()) {
            IOUtils.copy(gzipper, bout);
            return bout.toByteArray();
        }
    }

    protected SOAPMessage createSoapMessageWithAttachments(String messageId) throws Exception {
        MessageFactory factory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage message = factory.createMessage();

        DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
        dbFactory.setNamespaceAware(true);
        DocumentBuilder builder = dbFactory.newDocumentBuilder();

        String datasetPath = "dataset/as4/SOAPMessage4_compressed.xml";
        String datasetString = IOUtils.toString(getClass().getClassLoader().getResourceAsStream(datasetPath), StandardCharsets.UTF_8);
        datasetString = StringUtils.replace(datasetString, "MESSAGE_ID", messageId);

        // Append PartInfo for cid:attachment to PayloadInfo
        String attachmentPartInfo = "<eb:PartInfo href=\"cid:attachment\">" +
                "<eb:PartProperties>" +
                "<eb:Property name=\"MimeType\">application/pdf</eb:Property>" +
                "<eb:Property name=\"CompressionType\">application/gzip</eb:Property>" +
                "</eb:PartProperties>" +
                "</eb:PartInfo>";
        datasetString = datasetString.replace("</eb:PayloadInfo>", attachmentPartInfo + "</eb:PayloadInfo>");

        Document document = builder.parse(new ByteArrayInputStream(datasetString.getBytes(StandardCharsets.UTF_8)));
        DOMSource domSource = new DOMSource(document);
        SOAPPart soapPart = message.getSOAPPart();
        soapPart.setContent(domSource);

        // Attachment 1: cid:message (XML payload, small, in-memory)
        byte[] xmlBytes = "<hello>world</hello>".getBytes(StandardCharsets.UTF_8);
        AttachmentPart ap1 = message.createAttachmentPart();
        ap1.setDataHandler(new DataHandler(new ByteArrayDataSource(SoapSampleUtil.compress(xmlBytes), "text/xml")));
        ap1.setContentId("cid:message");
        message.addAttachmentPart(ap1);

        // Attachment 2: cid:attachment (PDF payload, file-backed AttachmentDataSource)
        byte[] pdfBytes = new byte[200 * 1024];
        new Random(42).nextBytes(pdfBytes);
        AttachmentDataSource ads = createCachedAttachmentDataSource(pdfBytes, "application/pdf");
        AttachmentPart ap2 = message.createAttachmentPart();
        ap2.setDataHandler(new DataHandler(ads));
        ap2.setContentId("cid:attachment");
        message.addAttachmentPart(ap2);

        String pModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc4Action", "", "pushTestcase1tc4Action");
        message.setProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKey);
        message.setProperty(DomainContextProvider.HEADER_DOMIBUS_DOMAIN, DomainService.DEFAULT_DOMAIN.getCode());

        return message;
    }

    protected File getBackingTempFile(AttachmentDataSource ads) {
        try {
            Field cacheField = AttachmentDataSource.class.getDeclaredField("cache");
            cacheField.setAccessible(true);
            CachedOutputStream cos = (CachedOutputStream) cacheField.get(ads);
            if (cos == null) {
                return null;
            }
            return cos.getTempFile();
        } catch (Exception e) {
            throw new RuntimeException("Failed to extract backing temp file from AttachmentDataSource", e);
        }
    }

    protected File getAttachmentTempFile(SOAPMessage soapMessage, String contentId) {
        Iterator iterator = soapMessage.getAttachments();
        while (iterator.hasNext()) {
            AttachmentPart ap = (AttachmentPart) iterator.next();
            if (contentId.equals(ap.getContentId())) {
                DataSource ds;
                try {
                    ds = ap.getDataHandler().getDataSource();
                } catch (SOAPException e) {
                    throw new RuntimeException("Failed to get DataSource for attachment " + contentId, e);
                }
                if (ds instanceof AttachmentDataSource) {
                    return getBackingTempFile((AttachmentDataSource) ds);
                }
            }
        }
        return null;
    }
}
