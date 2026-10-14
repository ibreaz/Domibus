package eu.domibus.ext.rest;


import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static eu.domibus.core.spi.payload.DomibusPayloadManagerSpi.DOMIBUS_DATABASE_SPI;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


public class UserMessagePayloadExtResourceIT extends AbstractTomcatTestIT {

    public static final String TEST_ENDPOINT_DOWNLOAD_PAYLOAD_IDS = "/ext/messages/ids/{messageEntityId}/payloads/{cid}";
    public static final String TEST_ENDPOINT_DOWNLOAD_PAYLOAD_MESSAGE_IDS = "/ext/messages/{messageId}/payloads/{cid}";

    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String OCTET_STREAM_MIME_TYPE = "application/octet-stream";
    private static final String PAYLOAD_CID = "message";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, downloaded compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    UserMessageValidatorSpi userMessageValidatorSpi;

    @Autowired
    UserMessagePayloadExtResource payloadExtResource;

    @Autowired
    MessageDaoTestUtil messageDaoTestUtil;

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webAppContext;

   /* @Autowired
    NotUsedDatabasePayloadPersistence databasePayloadPersistence;*/

    @Autowired
    UserMessageService userMessageService;

    @Autowired
    PartInfoService partInfoService;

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
        mockMvc = MockMvcBuilders.webAppContextSetup(webAppContext)
                .build();
    }

    @BeforeEach
    public void setUpMessageWithPayload() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "UserMessagePayloadExtResourceIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDownMessageWithPayload() {
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @Test
    public void testPayloadValidation_ok() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "hello.txt",
                MediaType.TEXT_PLAIN_VALUE,
                "Hello, World!".getBytes()
        );

        mockMvc.perform(multipart("/ext/messages/payloads/validation")
                        .file(file)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                        .with(csrfCookie())
                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();
    }

    @Test
    @Transactional
    public void testDownloadPayload_messageIds() throws Exception {
        // when
        String cid = "message";
        String content = "hello world";

        final UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog("myMessage", new Date());
        UserMessage userMessage = userMessageService.getByMessageEntityId(userMessageLog.getEntityId());

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:" + cid);
        partInfo.setBinaryData(content.getBytes(StandardCharsets.UTF_8));
        partInfo.setMime("application/text");
        partInfo.setPayloadManagerSPI(DOMIBUS_DATABASE_SPI);
        partInfo.loadBinary();
        partInfoService.create(partInfo, userMessage);


        MvcResult result = mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_MESSAGE_IDS, userMessage.getMessageId(), cid)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        // then
        String resultContent = result.getResponse().getContentAsString();
        Assertions.assertEquals(content, resultContent);
    }

    @Test
    @Transactional
    public void testDownloadPayload_messageIds_messageNotFound() throws Exception {
        // when
        String cid = "message";

        mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_MESSAGE_IDS, "notFound", cid)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().isNotFound())
                .andReturn();
    }

    @Test
    @Transactional
    public void testDownloadPayload() throws Exception {
        // when
        String cid = "message";
        String content = "hello world";

        final UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog("myMessage", new Date());
        UserMessage userMessage = userMessageService.getByMessageEntityId(userMessageLog.getEntityId());

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:" + cid);
        partInfo.setBinaryData(content.getBytes(StandardCharsets.UTF_8));
        partInfo.setMime("application/text");
        partInfo.setPayloadManagerSPI(DOMIBUS_DATABASE_SPI);
        partInfo.loadBinary();
        partInfoService.create(partInfo, userMessage);


        MvcResult result = mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_IDS, userMessage.getEntityId(), cid)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        // then
        String resultContent = result.getResponse().getContentAsString();
        Assertions.assertEquals(content, resultContent);
    }

    @Test
    @Transactional
    public void testDownloadPayload_messageNotFound() throws Exception {
        // when
        String cid = "message";

        mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_IDS, 16546546L, cid)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().isNotFound())
                .andReturn();
    }

    @Test
    @Transactional
    public void testDownloadPayload_notAllowed() throws Exception {
        // when
        String cid = "message";
        String content = "hello world";

        final UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog("myMessage", new Date());
        UserMessage userMessage = userMessageService.getByMessageEntityId(userMessageLog.getEntityId());

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:" + cid);
        partInfo.setBinaryData(content.getBytes(StandardCharsets.UTF_8));
        partInfo.setMime("application/text");
        partInfo.loadBinary();
        partInfoService.create(partInfo, userMessage);


        MvcResult result = mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_IDS, userMessage.getEntityId(), cid)
                        .with(httpBasic("user", TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().is4xxClientError())
                .andReturn();
        // then
        String contentResult = result.getResponse().getContentAsString();
        Exception resultList = objectMapper.readValue(contentResult, Exception.class);
        Assertions.assertTrue(resultList.getMessage()
                .contains("You are not allowed to handle this message [myMessage]. You are authorized as [urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1]"));
    }

    /**
     * Known bug P8: the body is decompressed, but the Content-Type is the gzip one.
     * This test is updated by the step 5.4 of the EDELIVERY-9001 plan.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadPayload_whenSentPayloadIsCompressed_returnsOriginalPayloadWithGzipContentType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        submitMessageWithPayload();
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");

        // when
        MvcResult result = downloadPayload();

        // then
        assertEquals(GZIP_MIME_TYPE, result.getResponse().getContentType());
        assertArrayEquals(XML_PAYLOAD, result.getResponse().getContentAsByteArray());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadPayload_whenSentOnLegWithoutCompression_returnsOriginalPayloadWithOriginalContentType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithoutCompression();
        submitMessageWithPayload();
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the leg does not compress payloads");

        // when
        MvcResult result = downloadPayload();

        // then
        assertEquals(XML_MIME_TYPE, result.getResponse().getContentType());
        assertArrayEquals(XML_PAYLOAD, result.getResponse().getContentAsByteArray());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadPayload_whenReceivedPayloadIsCompressed_returnsOriginalPayloadWithOriginalContentType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4_compressed.xml", true);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertTrue(partInfo.getCompressed(), "precondition: the received payload is marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the CompressionType property is removed on reception");

        // when
        MvcResult result = downloadPayload();

        // then
        assertEquals(XML_MIME_TYPE, result.getResponse().getContentType());
        assertArrayEquals(XML_PAYLOAD, result.getResponse().getContentAsByteArray());
    }

    /**
     * Known bug P9: with payload encryption, the Content-Type is application/octet-stream,
     * because the decrypting data source reports this type on reception.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void downloadPayload_whenReceivedPayloadIsNotCompressed_returnsOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPModeWithCompression();
        receiveMessage("SOAPMessage4.xml", false);
        PartInfo partInfo = findStoredPartInfo(storedOnDisk, encrypted);
        assertFalse(partInfo.getCompressed(), "precondition: the received payload is not marked as compressed");
        assertFalse(hasCompressionTypeProperty(partInfo), "precondition: the received payload has no CompressionType property");

        // when
        MvcResult result = downloadPayload();

        // then
        assertEquals(receivedUncompressedContentType(encrypted), result.getResponse().getContentType());
        assertArrayEquals(XML_PAYLOAD, result.getResponse().getContentAsByteArray());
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

    private String receivedUncompressedContentType(boolean encrypted) {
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

    private MvcResult downloadPayload() throws Exception {
        return mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD_PAYLOAD_IDS, findMessageEntityId(), PAYLOAD_CID)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();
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
