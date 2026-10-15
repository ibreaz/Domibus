package eu.domibus.core.message.pull;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.soap.AttachmentPart;
import jakarta.xml.soap.SOAPMessage;
import org.apache.commons.io.IOUtils;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the attachment of a pulled message, built from the payload loaded from the database or disk:
 * in the response to the pull request and in the message rebuilt when its receipt arrives, on a leg without non-repudiation.
 *
 * @author maierga
 * @since 6.0
 */
public class PullMessagePayloadIT extends AbstractTomcatTestIT {

    private static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";
    private static final String PULL_REQUEST_DATASET = "soapEnvelope-PullRequest-defaultTemplate.xml";
    private static final String PULL_RECEIPT_DATASET = "soapEnvelope-SignalMessage-receipt-pull.xml";
    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, pulled by the other access point</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private SoapUtil soapUtil;

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    @Autowired
    private AS4ReceiptService as4ReceiptService;

    @Autowired
    private ResponseHandler responseHandler;

    @Autowired
    @Qualifier("jaxbContextEBMS")
    private JAXBContext jaxbContext;

    @Autowired
    private XMLUtil xmlUtil;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private String messageId;
    private Long messageEntityId;

    private record BuiltAttachment(String contentType, String dataHandlerContentType, byte[] content) {
    }

    private record ReceiptCheck(BuiltAttachment rebuiltAttachment, ReliabilityChecker.CheckResult reliabilityCheckResult) {
    }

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
        messageId = "PullMessagePayloadIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDown() {
        Mockito.reset(reliabilityChecker);
        if (messageEntityId != null) {
            errorLogService.deleteErrorLogsByMessageIdInError(List.of(messageEntityId));
        }
        itTestsService.deleteAllMessages(messageId);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void pullRequest_whenPayloadIsCompressed_returnsGzipAttachmentWithGzipMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPullPModeWithoutNonRepudiation(true);
        submitMessageToPull();
        assertStoredPayload(storedOnDisk, encrypted, true);

        // when
        SOAPMessage pulledMessage = receivePullRequest();

        // then
        BuiltAttachment attachment = readSingleAttachment(pulledMessage);
        assertGzipAttachment(attachment);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void pullRequest_whenLegDoesNotCompressPayloads_returnsOriginalAttachmentWithOriginalMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPullPModeWithoutNonRepudiation(false);
        submitMessageToPull();
        assertStoredPayload(storedOnDisk, encrypted, false);

        // when
        SOAPMessage pulledMessage = receivePullRequest();

        // then
        BuiltAttachment attachment = readSingleAttachment(pulledMessage);
        assertOriginalAttachment(attachment);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void pullReceipt_whenPayloadIsCompressed_rebuildsMessageWithGzipAttachmentAndAcknowledgesIt(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPullPModeWithoutNonRepudiation(true);
        submitMessageToPull();
        assertStoredPayload(storedOnDisk, encrypted, true);
        SOAPMessage pulledMessage = receivePullRequest();

        // when
        ReceiptCheck receiptCheck = receivePullReceipt(pulledMessage);

        // then
        assertGzipAttachment(receiptCheck.rebuiltAttachment());
        assertEquals(ReliabilityChecker.CheckResult.OK, receiptCheck.reliabilityCheckResult());
        assertEquals(MessageStatus.ACKNOWLEDGED, findMessageLog().getMessageStatus());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void pullReceipt_whenLegDoesNotCompressPayloads_rebuildsMessageWithOriginalAttachmentAndAcknowledgesIt(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPullPModeWithoutNonRepudiation(false);
        submitMessageToPull();
        assertStoredPayload(storedOnDisk, encrypted, false);
        SOAPMessage pulledMessage = receivePullRequest();

        // when
        ReceiptCheck receiptCheck = receivePullReceipt(pulledMessage);

        // then
        assertOriginalAttachment(receiptCheck.rebuiltAttachment());
        assertEquals(ReliabilityChecker.CheckResult.OK, receiptCheck.reliabilityCheckResult());
        assertEquals(MessageStatus.ACKNOWLEDGED, findMessageLog().getMessageStatus());
    }

    private SOAPMessage receivePullRequest() throws Exception {
        try (MockedStatic<PhaseInterceptorChain> phaseInterceptorChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            phaseInterceptorChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());
            SOAPMessage pulledMessage = itTestsService.receiveMessage(PULL_REQUEST_DATASET, null, false, null);
            assertEquals(MessageStatus.WAITING_FOR_RECEIPT, findMessageLog().getMessageStatus(), "precondition: the message is pulled");
            return pulledMessage;
        }
    }

    private ReceiptCheck receivePullReceipt(SOAPMessage pulledMessage) throws Exception {
        SOAPMessage receipt = generateReceiptWithoutNonRepudiation(pulledMessage);
        ReliabilityChecker realReliabilityChecker = createRealReliabilityChecker();
        List<ReceiptCheck> receiptChecks = new ArrayList<>();
        Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                .thenAnswer(invocation -> {
                    SOAPMessage rebuiltMessage = invocation.getArgument(0);
                    ReliabilityChecker.CheckResult result = realReliabilityChecker.check(rebuiltMessage, receipt, responseHandler.verifyResponse(receipt, messageId),
                            invocation.getArgument(3), invocation.getArgument(4));
                    receiptChecks.add(new ReceiptCheck(readSingleAttachment(rebuiltMessage), result));
                    return result;
                });

        try (MockedStatic<PhaseInterceptorChain> phaseInterceptorChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            phaseInterceptorChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());
            itTestsService.receiveMessage(PULL_RECEIPT_DATASET, messageId, false, null);
        }
        assertEquals(1, receiptChecks.size(), "precondition: the pulled message is rebuilt and checked once");
        return receiptChecks.get(0);
    }

    private SOAPMessage generateReceiptWithoutNonRepudiation(SOAPMessage pulledMessage) throws Exception {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        return as4ReceiptService.generateReceipt(pulledMessage, userMessage, ReplyPattern.RESPONSE, false, false, false);
    }

    private ReliabilityChecker createRealReliabilityChecker() {
        ReliabilityChecker realReliabilityChecker = new ReliabilityChecker();
        ReflectionTestUtils.setField(realReliabilityChecker, "jaxbContext", jaxbContext);
        ReflectionTestUtils.setField(realReliabilityChecker, "xmlUtil", xmlUtil);
        ReflectionTestUtils.setField(realReliabilityChecker, "soapUtil", soapUtil);
        ReflectionTestUtils.setField(realReliabilityChecker, "domibusPropertyProvider", domibusPropertyProvider);
        return realReliabilityChecker;
    }

    private BuiltAttachment readSingleAttachment(SOAPMessage soapMessage) throws Exception {
        assertEquals(1, soapMessage.countAttachments(), "precondition: the message has one attachment");
        Iterator<AttachmentPart> attachments = soapMessage.getAttachments();
        AttachmentPart attachment = attachments.next();
        DataHandler dataHandler = attachment.getDataHandler();
        try (InputStream inputStream = dataHandler.getInputStream()) {
            return new BuiltAttachment(attachment.getContentType(), dataHandler.getContentType(), IOUtils.toByteArray(inputStream));
        }
    }

    private void assertGzipAttachment(BuiltAttachment attachment) throws IOException {
        assertEquals(GZIP_MIME_TYPE, attachment.contentType());
        assertEquals(GZIP_MIME_TYPE, attachment.dataHandlerContentType());
        assertArrayEquals(XML_PAYLOAD, decompress(attachment.content()));
    }

    private void assertOriginalAttachment(BuiltAttachment attachment) {
        assertEquals(XML_MIME_TYPE, attachment.contentType());
        assertEquals(XML_MIME_TYPE, attachment.dataHandlerContentType());
        assertArrayEquals(XML_PAYLOAD, attachment.content());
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

    private void uploadPullPModeWithoutNonRepudiation(boolean compressPayloads) throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("<reliability name=\"AS4Reliability\" nonRepudiation=\"true\"", "<reliability name=\"AS4Reliability\" nonRepudiation=\"false\"");
        if (!compressPayloads) {
            toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        }
        uploadPMode(SERVICE_PORT, toReplace);
    }

    private void submitMessageToPull() throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(XML_PAYLOAD, XML_MIME_TYPE));
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.setMpc(PULL_MPC);
        submission.getPayloads().clear();
        submission.addPayload(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null));
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        assertEquals(MessageStatus.READY_TO_PULL, findMessageLog().getMessageStatus(), "precondition: the message is ready to be pulled");
    }

    private UserMessageLog findMessageLog() {
        return userMessageLogDao.findByEntityId(messageEntityId);
    }

    private void assertStoredPayload(boolean storedOnDisk, boolean encrypted, boolean compressed) {
        PartInfo partInfo = partInfoDao.findPartInfoByUserMessageEntityId(messageEntityId).get(0);
        assertEquals(encrypted, partInfo.isEncrypted(), "precondition: payload encryption");
        assertEquals(compressed, hasCompressionTypeProperty(partInfo), "precondition: payload compression");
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
        for (PartProperty property : partInfo.getPartProperties()) {
            if (MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getName())
                    && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue())) {
                return true;
            }
        }
        return false;
    }

    private byte[] decompress(byte[] gzipContent) throws IOException {
        try (InputStream inputStream = new GZIPInputStream(new ByteArrayInputStream(gzipContent))) {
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
