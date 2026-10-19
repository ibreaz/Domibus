package eu.domibus.core.ebms3.sender;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.common.JPAConstants;
import eu.domibus.core.ebms3.sender.client.DispatchClientProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.BodyPart;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.xml.soap.AttachmentPart;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.findAll;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * Tests what is sent on the wire for an outgoing payload, compressed or not: the attachment Content-Type,
 * the MimeType of the encrypted attachment and the stored mime, compressed flag and part properties.
 *
 * @author maierga
 * @since 6.0
 */
@WireMockTest
public class OutgoingPayloadWireFormatIT extends AbstractTomcatTestIT {

    private static final String MSH_PATH = "/domibus/services/msh";
    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String BLACKLISTED_MIME_TYPE = "image/jpeg";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final String EBMS_NAMESPACE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String XML_ENCRYPTION_NAMESPACE = "http://www.w3.org/2001/04/xmlenc#";
    private static final String ATTACHMENT_CONTENT_ONLY_TYPE = "http://docs.oasis-open.org/wss/oasis-wss-SwAProfile-1.1#Attachment-Content-Only";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, sent on the wire</hello>".getBytes(StandardCharsets.UTF_8);
    private static final byte[] JPEG_PAYLOAD = "not really a jpeg, but blacklisted for compression".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private MessageSchedulingService messageSchedulingService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoDao partInfoDao;

    @Autowired
    private PayloadEncryptionService payloadEncryptionService;

    @Autowired
    private UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    @Autowired
    private MessageSenderListener messageSenderListener;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    @Autowired
    private DispatchClientProvider dispatchClientProvider;

    @Autowired
    private DomainContextProvider domainContextProvider;

    @Autowired
    private SecurityProfileService securityProfileService;

    @PersistenceContext(unitName = JPAConstants.PERSISTENCE_UNIT_NAME)
    private EntityManager em;

    @TempDir
    private Path payloadStorageDirectory;

    private final List<JmsMessage> queuedMessages = new ArrayList<>();
    private final List<DispatchedAttachment> dispatchedAttachments = new ArrayList<>();
    private int wireMockPort;
    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
    private String messageId;

    /**
     * An attachment of the SOAP message given to the dispatcher, before signing and encryption.
     */
    private record DispatchedAttachment(String contentType, String dataHandlerContentType, byte[] content) {
    }

    /**
     * The encrypted attachment as received by the other access point.
     */
    private record WireAttachment(String contentType, String encryptedDataMimeType) {
    }

    static Stream<Arguments> storageAndEncryption() {
        return Stream.of(
                Arguments.of(false, false),
                Arguments.of(false, true),
                Arguments.of(true, false),
                Arguments.of(true, true));
    }

    @BeforeEach
    public void setUp(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatRecordsQueuedMessages());
        wireMockPort = wireMockRuntimeInfo.getHttpPort();
        messageId = "OutgoingPayloadWireFormatIT-" + UUID.randomUUID() + "@domibus.eu";
        stubOtherAccessPoint();
        dispatchThroughRealDispatcher();
    }

    @AfterEach
    public void tearDown() {
        restoreUserMessageValidatorSpi();
        Mockito.reset(mshDispatcher, reliabilityChecker);
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenPayloadIsCompressed_storesOriginalMimeAndSendsGzipAttachmentWithGzipMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessage(XML_PAYLOAD, XML_MIME_TYPE, XML_MIME_TYPE);

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, XML_MIME_TYPE, true, XML_MIME_TYPE);
        DispatchedAttachment dispatchedAttachment = findDispatchedAttachment();
        assertEquals(GZIP_MIME_TYPE, dispatchedAttachment.contentType());
        assertEquals(GZIP_MIME_TYPE, dispatchedAttachment.dataHandlerContentType());
        assertArrayEquals(XML_PAYLOAD, decompress(dispatchedAttachment.content()));
        assertWireAttachment(GZIP_MIME_TYPE);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenPayloadMimeTypeIsBlacklisted_sendsOriginalAttachmentWithOriginalMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessage(JPEG_PAYLOAD, BLACKLISTED_MIME_TYPE, BLACKLISTED_MIME_TYPE);

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, BLACKLISTED_MIME_TYPE, false, BLACKLISTED_MIME_TYPE);
        assertDispatchedOriginalAttachment(BLACKLISTED_MIME_TYPE, JPEG_PAYLOAD);
        assertWireAttachment(BLACKLISTED_MIME_TYPE);
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenLegDoesNotCompressPayloads_sendsOriginalAttachmentWithDataHandlerMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessage(XML_PAYLOAD, XML_MIME_TYPE, XML_MIME_TYPE);

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, XML_MIME_TYPE, false, XML_MIME_TYPE);
        assertDispatchedOriginalAttachment(XML_MIME_TYPE, XML_PAYLOAD);
        assertWireAttachment(XML_MIME_TYPE);
    }

    /**
     * The stored and sent MIME type is the MimeType property, not the type of the submitted datahandler.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenDataHandlerHasOctetStreamTypeOnLegWithoutCompression_sendsMimeTypeProperty(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessage(XML_PAYLOAD, OCTET_STREAM_MIME_TYPE, XML_MIME_TYPE);

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, XML_MIME_TYPE, false, XML_MIME_TYPE);
        assertDispatchedOriginalAttachment(XML_MIME_TYPE, XML_PAYLOAD);
        assertWireAttachment(XML_MIME_TYPE);
    }

    /**
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenUploadedPayloadIsCompressed_storesOriginalMimeAndSendsGzipAttachmentWithGzipMimeType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload(mimeTypeProperty(XML_MIME_TYPE));
        uploadPayload();
        messageSchedulingService.scheduleIfAutoSendEnabled(userMessageDao.findByMessageId(messageId));

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, XML_MIME_TYPE, true, XML_MIME_TYPE);
        DispatchedAttachment dispatchedAttachment = findDispatchedAttachment();
        assertEquals(GZIP_MIME_TYPE, dispatchedAttachment.contentType());
        assertEquals(GZIP_MIME_TYPE, dispatchedAttachment.dataHandlerContentType());
        assertArrayEquals(XML_PAYLOAD, decompress(dispatchedAttachment.content()));
        assertWireAttachment(GZIP_MIME_TYPE);
    }

    /**
     * The uploaded payload is compressed without the MimeType property, so the property is added with the type of the uploaded payload.
     * The validator SPI mock of the IT context is deactivated, because it reads the uploaded stream and the payload would be stored empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void sendMessage_whenUploadedPayloadIsCompressedWithoutMimeTypeProperty_sendsMimeTypePropertyOfUploadedPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        deactivateUserMessageValidatorSpi();
        submitMessageWithPayloadToUpload(new ArrayList<>());
        uploadPayload();
        messageSchedulingService.scheduleIfAutoSendEnabled(userMessageDao.findByMessageId(messageId));

        // when
        sendQueuedMessage();

        // then
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertStoredMetadata(partInfo, XML_MIME_TYPE, true, XML_MIME_TYPE);
        DispatchedAttachment dispatchedAttachment = findDispatchedAttachment();
        assertEquals(GZIP_MIME_TYPE, dispatchedAttachment.contentType());
        assertArrayEquals(XML_PAYLOAD, decompress(dispatchedAttachment.content()));
        assertWireAttachment(GZIP_MIME_TYPE);
        Map<String, String> wirePartProperties = findWirePartProperties();
        assertEquals(GZIP_MIME_TYPE, wirePartProperties.get(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(XML_MIME_TYPE, wirePartProperties.get(MIME_TYPE_PROPERTY));
    }

    private JMSManagerImpl createJmsManagerThatRecordsQueuedMessages() {
        return new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                queuedMessages.add(message);
            }
        };
    }

    private void sendQueuedMessage() {
        assertEquals(1, queuedMessages.size(), "precondition: the message is queued for sending once");
        JmsMessage queuedMessage = queuedMessages.get(0);
        messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage(DomainService.DEFAULT_DOMAIN.getCode(),
                queuedMessage.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID), queuedMessage.getStringProperty(MessageConstants.MESSAGE_ID)));
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    }

    private void stubOtherAccessPoint() throws Exception {
        stubFor(post(urlEqualTo(MSH_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/soap+xml")
                        .withBody(getAS4Response("validAS4Response.xml"))));
        Mockito.when(reliabilityChecker.check(any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any()))
                .thenReturn(ReliabilityChecker.CheckResult.OK);
    }

    private void dispatchThroughRealDispatcher() throws Exception {
        MSHDispatcher realDispatcher = createRealDispatcher();
        Mockito.doAnswer(invocation -> {
            recordDispatchedAttachments(invocation.getArgument(0));
            return realDispatcher.dispatch(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                    invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5));
        }).when(mshDispatcher).dispatch(any(), anyString(), anyBoolean(), any(), any(), anyString());
    }

    private MSHDispatcher createRealDispatcher() {
        MSHDispatcher realDispatcher = new MSHDispatcher();
        ReflectionTestUtils.setField(realDispatcher, "dispatchClientProvider", dispatchClientProvider);
        ReflectionTestUtils.setField(realDispatcher, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(realDispatcher, "domainContextProvider", domainContextProvider);
        ReflectionTestUtils.setField(realDispatcher, "securityProfileService", securityProfileService);
        return realDispatcher;
    }

    private void recordDispatchedAttachments(SOAPMessage soapMessage) throws Exception {
        Iterator<AttachmentPart> attachments = soapMessage.getAttachments();
        while (attachments.hasNext()) {
            AttachmentPart attachment = attachments.next();
            DataHandler dataHandler = attachment.getDataHandler();
            try (InputStream inputStream = dataHandler.getInputStream()) {
                dispatchedAttachments.add(new DispatchedAttachment(attachment.getContentType(), dataHandler.getContentType(), IOUtils.toByteArray(inputStream)));
            }
        }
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
        uploadPMode(wireMockPort);
    }

    private void uploadPModeWithoutCompression() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"true\"", "compressPayloads=\"false\"");
        uploadPMode(wireMockPort, toReplace);
    }

    private void submitMessage(byte[] content, String dataHandlerMimeType, String mimeTypeProperty) throws Exception {
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(content, dataHandlerMimeType));
        submitMessage(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, mimeTypeProperty(mimeTypeProperty), false, null, null));
    }

    private Collection<Submission.TypedProperty> mimeTypeProperty(String mimeType) {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, mimeType));
        return payloadProperties;
    }

    private void submitMessageWithPayloadToUpload(Collection<Submission.TypedProperty> payloadProperties) throws Exception {
        Submission.Payload payload = new Submission.Payload(SubmissionUtil.PAYLOAD_ID, null, payloadProperties, false, null, null);
        payload.setPayloadSize(-1);
        submitMessage(payload);
    }

    private void submitMessage(Submission.Payload payload) throws Exception {
        Submission submission = submissionUtil.createSubmission(messageId);
        submission.getPayloads().clear();
        submission.addPayload(payload);
        messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
    }

    private void uploadPayload() {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        partInfoService.storePayloadContent(userMessage, SubmissionUtil.PAYLOAD_ID, new ByteArrayInputStream(XML_PAYLOAD), XML_MIME_TYPE, PayloadType.MANUAL_UPLOAD);
    }

    private PartInfo findStoredPartInfo(boolean storedOnDisk, boolean encrypted) {
        Long messageEntityId = userMessageDao.findByMessageId(messageId).getEntityId();
        PartInfo partInfo = partInfoDao.findPartInfoByUserMessageEntityId(messageEntityId).get(0);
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

    /**
     * The compressed flag is read from the database, because the entity getter returns false also when the flag is not set.
     */
    private void assertStoredMetadata(PartInfo partInfo, String expectedMime, boolean expectedCompressed, String expectedMimeTypeProperty) {
        assertEquals(expectedMime, partInfo.getMime());
        assertEquals(expectedCompressed, findStoredCompressedFlag(partInfo));
        assertEquals(expectedCompressed, hasCompressionTypeProperty(partInfo));
        assertEquals(expectedMimeTypeProperty, partInfo.getMimeProperty());
    }

    private Boolean findStoredCompressedFlag(PartInfo partInfo) {
        return em.createQuery("select pi.compressed from PartInfo pi where pi.entityId = :ENTITY_ID", Boolean.class)
                .setParameter("ENTITY_ID", partInfo.getEntityId())
                .getSingleResult();
    }

    private void assertDispatchedOriginalAttachment(String expectedMimeType, byte[] expectedContent) {
        DispatchedAttachment dispatchedAttachment = findDispatchedAttachment();
        assertEquals(expectedMimeType, dispatchedAttachment.contentType());
        assertEquals(expectedMimeType, dispatchedAttachment.dataHandlerContentType());
        assertArrayEquals(expectedContent, dispatchedAttachment.content());
    }

    private DispatchedAttachment findDispatchedAttachment() {
        assertEquals(1, dispatchedAttachments.size(), "precondition: the message is dispatched once, with one attachment");
        return dispatchedAttachments.get(0);
    }

    private void assertWireAttachment(String expectedEncryptedDataMimeType) throws Exception {
        WireAttachment wireAttachment = findWireAttachment();
        assertEquals(OCTET_STREAM_MIME_TYPE, wireAttachment.contentType());
        assertEquals(expectedEncryptedDataMimeType, wireAttachment.encryptedDataMimeType());
    }

    private WireAttachment findWireAttachment() throws Exception {
        List<LoggedRequest> requests = findAll(postRequestedFor(urlEqualTo(MSH_PATH)));
        assertEquals(1, requests.size(), "precondition: the other access point receives the message once");
        LoggedRequest request = requests.get(0);
        MimeMultipart multipart = new MimeMultipart(new ByteArrayDataSource(request.getBody(), request.getHeader("Content-Type")));
        assertEquals(2, multipart.getCount(), "precondition: the message has the SOAP envelope and one attachment");
        String encryptedDataMimeType = findAttachmentEncryptedDataMimeType(multipart.getBodyPart(0));
        return new WireAttachment(multipart.getBodyPart(1).getHeader("Content-Type")[0], encryptedDataMimeType);
    }

    private Map<String, String> findWirePartProperties() throws Exception {
        List<LoggedRequest> requests = findAll(postRequestedFor(urlEqualTo(MSH_PATH)));
        assertEquals(1, requests.size(), "precondition: the other access point receives the message once");
        LoggedRequest request = requests.get(0);
        MimeMultipart multipart = new MimeMultipart(new ByteArrayDataSource(request.getBody(), request.getHeader("Content-Type")));
        Document envelope = parseEnvelope(multipart.getBodyPart(0));
        Map<String, String> partProperties = new HashMap<>();
        NodeList propertyElements = envelope.getElementsByTagNameNS(EBMS_NAMESPACE, "Property");
        for (int i = 0; i < propertyElements.getLength(); i++) {
            Element property = (Element) propertyElements.item(i);
            if ("PartProperties".equals(property.getParentNode().getLocalName())) {
                partProperties.put(property.getAttribute("name"), property.getTextContent());
            }
        }
        return partProperties;
    }

    private Document parseEnvelope(BodyPart envelopePart) throws Exception {
        DocumentBuilderFactory documentBuilderFactory = DocumentBuilderFactory.newInstance();
        documentBuilderFactory.setNamespaceAware(true);
        try (InputStream inputStream = envelopePart.getInputStream()) {
            return documentBuilderFactory.newDocumentBuilder().parse(inputStream);
        }
    }

    private String findAttachmentEncryptedDataMimeType(BodyPart envelopePart) throws Exception {
        Document envelope = parseEnvelope(envelopePart);
        List<String> mimeTypes = new ArrayList<>();
        NodeList encryptedDataElements = envelope.getElementsByTagNameNS(XML_ENCRYPTION_NAMESPACE, "EncryptedData");
        for (int i = 0; i < encryptedDataElements.getLength(); i++) {
            Element encryptedData = (Element) encryptedDataElements.item(i);
            if (ATTACHMENT_CONTENT_ONLY_TYPE.equals(encryptedData.getAttribute("Type"))) {
                mimeTypes.add(encryptedData.getAttribute("MimeType"));
            }
        }
        assertEquals(1, mimeTypes.size(), "precondition: the attachment is encrypted");
        return mimeTypes.get(0);
    }

    private boolean hasCompressionTypeProperty(PartInfo partInfo) {
        if (partInfo.getPartProperties() == null) {
            return false;
        }
        return partInfo.getPartProperties().stream()
                .anyMatch(property -> MessageConstants.COMPRESSION_PROPERTY_KEY.equals(property.getName())
                        && MessageConstants.COMPRESSION_PROPERTY_VALUE.equals(property.getValue()));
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
