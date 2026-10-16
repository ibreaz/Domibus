package eu.domibus.core.message.validation;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.message.validation.PayloadValidationMode;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.PropertyDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.MessageTestUtility;
import eu.domibus.test.common.SoapAttachmentTest;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.soap.SOAPMessage;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UserMessageValidatorSpiServiceTestIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageValidatorSpiServiceTestIT.class);

    private static final String INCOMING_VALIDATION = "incoming";
    private static final String COMPLETE_VALIDATION = "complete";
    private static final String DRAFT_VALIDATION = "draft";
    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final String USER_MESSAGE_VALIDATOR_SPI_FIELD = "userMessageValidatorSpi";
    private static final String PAYLOAD_CID = "message";
    private static final byte[] XML_PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world, validated compressed or not</hello>".getBytes(StandardCharsets.UTF_8);

    @Autowired
    UserMessageValidatorSpiService userMessageValidatorSpiService;

    @Autowired
    MshRoleDao mshRoleDao;

    @Autowired
    UserMessageValidatorSpiMock userMessageValidatorSpiMock;

    @Autowired
    private UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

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

    @TempDir
    private Path payloadStorageDirectory;

    private String originalAttachmentStorageLocation;
    private Boolean originalPayloadEncryptionActive;
    private Object originalJmsManager;
    private Object originalUserMessageValidatorSpi;
    private PayloadCapturingValidatorSpi payloadCapturingValidatorSpi;
    private String messageId;

    static Stream<Arguments> storageAndEncryption() {
        return Stream.of(
                Arguments.of(false, false),
                Arguments.of(false, true),
                Arguments.of(true, false),
                Arguments.of(true, true));
    }

    @Configuration
    static class ContextConfiguration {
        @Bean
        public UserMessageValidatorSpiMock userMessageValidatorSpiMock() {
            return new UserMessageValidatorSpiMock();
        }
    }

    @BeforeEach
    public void setUpPayloadCapture() {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalPayloadEncryptionActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE);
        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatDoesNotSend());
        messageId = "UserMessageValidatorSpiServiceTestIT-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    public void tearDownPayloadCapture() {
        restoreUserMessageValidatorSpi();
        itTestsService.deleteAllMessages(messageId);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Boolean.TRUE.equals(originalPayloadEncryptionActive));
    }

    @Test
    public void testUserMessageValidation() {
        userMessageValidatorSpiMock.resetCounters();

        final MessageTestUtility messageTestUtility = new MessageTestUtility();
        final UserMessage userMessage = messageTestUtility.createSampleUserMessage();
        userMessage.setMshRole(mshRoleDao.findByValue(MSHRole.SENDING));
        final List<PartInfo> partInfoList = messageTestUtility.createPartInfoList(userMessage);

        userMessageValidatorSpiService.validate(userMessage, partInfoList);

        assertEquals(1, userMessageValidatorSpiMock.getValidateUserMessageInvocations());
        assertEquals(0, userMessageValidatorSpiMock.getValidateDraftUserMessageInvocations());

        for (PartInfo partInfo : partInfoList) {
            try {
                LOG.debug("Consuming part info [{}]", partInfo.getHref());
                //double check that we can still consume the data handler after the payloads have been read by the validator
                IOUtils.toByteArray(partInfo.getPayloadDatahandler().getInputStream());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Test
    public void testDraftUserMessageValidationUsesDraftSpiMethodAndAllowsMissingPayloadContent() {
        userMessageValidatorSpiMock.resetCounters();

        final MessageTestUtility messageTestUtility = new MessageTestUtility();
        final UserMessage userMessage = messageTestUtility.createSampleUserMessage();
        userMessage.setMshRole(mshRoleDao.findByValue(MSHRole.SENDING));
        final List<PartInfo> partInfoList = messageTestUtility.createPartInfoList(userMessage);

        assertFalse(partInfoList.isEmpty());
        // draft placeholder: metadata exists but binary content not uploaded yet
        partInfoList.get(0).setPayloadDatahandler(null);

        userMessageValidatorSpiService.validate(userMessage, partInfoList, PayloadValidationMode.DRAFT);

        assertEquals(0, userMessageValidatorSpiMock.getValidateUserMessageInvocations());
        assertEquals(1, userMessageValidatorSpiMock.getValidateDraftUserMessageInvocations());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void validateIncomingMessage_whenReceivedPayloadIsCompressed_passesDecompressedPayloadWithCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPMode(SERVICE_PORT);
        capturePayloadsPassedToValidatorSpi();

        // when
        receiveMessage("SOAPMessage4_compressed.xml", true);

        // then
        assertStoredAs(findPartInfo(), storedOnDisk, encrypted);
        List<ValidatedPayload> validatedPayloads = payloadCapturingValidatorSpi.getValidatedPayloads();
        assertEquals(1, validatedPayloads.size());
        ValidatedPayload validatedPayload = validatedPayloads.get(0);
        assertEquals(INCOMING_VALIDATION, validatedPayload.validation());
        assertEquals(MessageConstants.COMPRESSION_PROPERTY_VALUE, validatedPayload.properties().get(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(XML_MIME_TYPE, validatedPayload.properties().get(MIME_TYPE_PROPERTY));
        assertEquals(XML_MIME_TYPE, validatedPayload.dataHandlerContentType(), "the decompressed content has the type from the MimeType property");
        assertArrayEquals(XML_PAYLOAD, validatedPayload.content());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void validateIncomingMessage_whenReceivedPayloadIsNotCompressed_passesOriginalPayload(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPMode(SERVICE_PORT);
        capturePayloadsPassedToValidatorSpi();

        // when
        receiveMessage("SOAPMessage4.xml", false);

        // then
        assertStoredAs(findPartInfo(), storedOnDisk, encrypted);
        List<ValidatedPayload> validatedPayloads = payloadCapturingValidatorSpi.getValidatedPayloads();
        assertEquals(1, validatedPayloads.size());
        ValidatedPayload validatedPayload = validatedPayloads.get(0);
        assertEquals(INCOMING_VALIDATION, validatedPayload.validation());
        assertFalse(validatedPayload.properties().containsKey(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(XML_MIME_TYPE, validatedPayload.properties().get(MIME_TYPE_PROPERTY));
        assertArrayEquals(XML_PAYLOAD, validatedPayload.content());
    }

    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void validate_whenPayloadIsSubmittedOnCompressingLeg_passesOriginalPayloadWithoutCompressionType(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPMode(SERVICE_PORT);
        capturePayloadsPassedToValidatorSpi();

        // when
        submitMessageWithPayload();

        // then
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");
        List<ValidatedPayload> validatedPayloads = payloadCapturingValidatorSpi.getValidatedPayloads();
        assertEquals(1, validatedPayloads.size());
        ValidatedPayload validatedPayload = validatedPayloads.get(0);
        assertEquals(COMPLETE_VALIDATION, validatedPayload.validation());
        assertFalse(validatedPayload.properties().containsKey(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(XML_MIME_TYPE, validatedPayload.properties().get(MIME_TYPE_PROPERTY));
        assertNull(validatedPayload.mime(), "the MIME type is set when the payload is stored, after the validation");
        assertArrayEquals(XML_PAYLOAD, validatedPayload.content());
    }

    /**
     * The upload and the scheduling are the two steps of {@code PayloadUploadOrchestratorService#storePayloadAndScheduleIfReady}.
     * The uploaded content is not read on upload, because reading it would leave the stored payload empty.
     */
    @ParameterizedTest(name = "storedOnDisk={0}, encrypted={1}")
    @MethodSource("storageAndEncryption")
    public void validate_whenPayloadIsUploadedOnCompressingLeg_passesPayloadWithoutCompressionTypeOnUploadAndDecompressedPayloadOnScheduling(boolean storedOnDisk, boolean encrypted) throws Exception {
        // given
        configurePayloadStorage(storedOnDisk, encrypted);
        uploadPMode(SERVICE_PORT);
        capturePayloadsPassedToValidatorSpi();
        submitMessageWithPayloadToUpload();
        List<ValidatedPayload> draftValidations = payloadCapturingValidatorSpi.getValidatedPayloads();
        assertEquals(1, draftValidations.size(), "precondition: the draft is validated on submit");
        assertEquals(DRAFT_VALIDATION, draftValidations.get(0).validation(), "precondition: the draft is validated on submit");
        payloadCapturingValidatorSpi.clear();

        // when
        payloadCapturingValidatorSpi.setReadContent(false);
        uploadPayload();
        payloadCapturingValidatorSpi.setReadContent(true);
        messageSchedulingService.scheduleIfAutoSendEnabled(userMessageDao.findByMessageId(messageId));

        // then
        PartInfo partInfo = findPartInfo();
        assertStoredAs(partInfo, storedOnDisk, encrypted);
        assertTrue(hasCompressionTypeProperty(partInfo), "precondition: the payload is compressed on the wire");
        List<ValidatedPayload> validatedPayloads = payloadCapturingValidatorSpi.getValidatedPayloads();
        assertEquals(2, validatedPayloads.size());
        ValidatedPayload uploadValidation = validatedPayloads.get(0);
        assertEquals(COMPLETE_VALIDATION, uploadValidation.validation());
        assertFalse(uploadValidation.properties().containsKey(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(XML_MIME_TYPE, uploadValidation.mime());
        ValidatedPayload schedulingValidation = validatedPayloads.get(1);
        assertEquals(COMPLETE_VALIDATION, schedulingValidation.validation());
        assertEquals(MessageConstants.COMPRESSION_PROPERTY_VALUE, schedulingValidation.properties().get(MessageConstants.COMPRESSION_PROPERTY_KEY));
        assertEquals(GZIP_MIME_TYPE, schedulingValidation.mime());
        assertEquals(XML_MIME_TYPE, schedulingValidation.dataHandlerContentType(), "the decompressed content has the type from the MimeType property");
        assertArrayEquals(XML_PAYLOAD, schedulingValidation.content());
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

    private void capturePayloadsPassedToValidatorSpi() {
        Object validatorDelegate = AopTestUtils.getUltimateTargetObject(userMessageValidatorServiceDelegate);
        originalUserMessageValidatorSpi = ReflectionTestUtils.getField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD);
        payloadCapturingValidatorSpi = new PayloadCapturingValidatorSpi();
        ReflectionTestUtils.setField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD, payloadCapturingValidatorSpi);
    }

    private void restoreUserMessageValidatorSpi() {
        if (originalUserMessageValidatorSpi == null) {
            return;
        }
        Object validatorDelegate = AopTestUtils.getUltimateTargetObject(userMessageValidatorServiceDelegate);
        ReflectionTestUtils.setField(validatorDelegate, USER_MESSAGE_VALIDATOR_SPI_FIELD, originalUserMessageValidatorSpi);
        originalUserMessageValidatorSpi = null;
    }

    private void submitMessageWithPayload() throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(XML_PAYLOAD, XML_MIME_TYPE));
        submitMessage(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null));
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

    private void uploadPayload() {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        partInfoService.storePayloadContent(userMessage, SubmissionUtil.PAYLOAD_ID, new ByteArrayInputStream(XML_PAYLOAD), XML_MIME_TYPE, PayloadType.MANUAL_UPLOAD);
    }

    private void receiveMessage(String dataset, boolean compressed) throws Exception {
        List<SoapAttachmentTest> attachments = new ArrayList<>();
        attachments.add(new SoapAttachmentTest(XML_PAYLOAD, PAYLOAD_CID));
        itTestsService.receiveMessage(dataset, messageId, compressed, attachments);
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

    /**
     * What the validator SPI received for one payload: the validation method, the MIME type, the datahandler content type,
     * the part properties and the content.
     */
    private record ValidatedPayload(String validation, String mime, String dataHandlerContentType, Map<String, String> properties, byte[] content) {
    }

    /**
     * Validator SPI that records the payloads it receives.
     */
    private static class PayloadCapturingValidatorSpi implements UserMessageValidatorSpi {

        private final List<ValidatedPayload> validatedPayloads = new ArrayList<>();
        private boolean readContent = true;

        @Override
        public void validateUserMessage(UserMessageDTO userMessage) {
            capture(COMPLETE_VALIDATION, userMessage);
        }

        @Override
        public void validateDraftUserMessage(UserMessageDTO userMessage) {
            capture(DRAFT_VALIDATION, userMessage);
        }

        @Override
        public void validateIncomingUserMessage(SOAPMessage request, UserMessageDTO userMessage) {
            capture(INCOMING_VALIDATION, userMessage);
        }

        @Override
        public void validatePayload(InputStream payload, String mimeType) {
            // not used by these tests
        }

        public List<ValidatedPayload> getValidatedPayloads() {
            return new ArrayList<>(validatedPayloads);
        }

        public void clear() {
            validatedPayloads.clear();
        }

        public void setReadContent(boolean readContent) {
            this.readContent = readContent;
        }

        private void capture(String validation, UserMessageDTO userMessage) {
            for (PartInfoDTO partInfo : userMessage.getPayloadInfo().getPartInfo()) {
                validatedPayloads.add(new ValidatedPayload(validation, partInfo.getMime(), getDataHandlerContentType(partInfo), getProperties(partInfo), getContent(partInfo)));
            }
        }

        private String getDataHandlerContentType(PartInfoDTO partInfo) {
            if (partInfo.getPayloadDatahandler() == null) {
                return null;
            }
            return partInfo.getPayloadDatahandler().getContentType();
        }

        private Map<String, String> getProperties(PartInfoDTO partInfo) {
            Map<String, String> properties = new HashMap<>();
            if (partInfo.getPartProperties() == null || partInfo.getPartProperties().getProperty() == null) {
                return properties;
            }
            for (PropertyDTO property : partInfo.getPartProperties().getProperty()) {
                properties.put(property.getName(), property.getValue());
            }
            return properties;
        }

        private byte[] getContent(PartInfoDTO partInfo) {
            if (!readContent || partInfo.getPayloadDatahandler() == null) {
                return null;
            }
            try (InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
                return IOUtils.toByteArray(inputStream);
            } catch (IOException e) {
                throw new IllegalStateException("Could not read the payload [" + partInfo.getHref() + "]", e);
            }
        }
    }
}
