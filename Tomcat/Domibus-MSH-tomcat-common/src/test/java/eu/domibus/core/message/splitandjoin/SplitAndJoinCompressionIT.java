package eu.domibus.core.message.splitandjoin;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.ebms3.sender.MessageSenderListener;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapSampleUtil;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.soap.AttachmentPart;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.MimeHeaders;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the payload of a split and join message is not compressed on a leg with compressPayloads=true:
 * the source message sent, its fragments and the source message rejoined on reception carry the original payload.
 *
 * @author maierga
 * @since 6.0
 */
public class SplitAndJoinCompressionIT extends AbstractTomcatTestIT {

    private static final String PMODE = "dataset/pmode/PModeTemplate_split_and_join_retention.xml";
    private static final String MIME_TYPE_PROPERTY = "MimeType";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final int FRAGMENT_COUNT = 3;
    private static final byte[] LARGE_XML_PAYLOAD = ("<root>" + "x".repeat(2 * 1024 * 1024) + "</root>").getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private SoapMessageSecurityUtil soapMessageSecurityUtil;

    @Autowired
    private MessageSenderListener messageSenderListener;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private MSHWebservice mshWebservice;

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    @Autowired
    private SplitAndJoinService splitAndJoinService;

    @Autowired
    private MessageGroupDao messageGroupDao;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @TempDir
    private Path payloadStorageDirectory;

    @TempDir
    private Path temporaryStorageDirectory;

    private final List<JmsMessage> queuedMessages = new CopyOnWriteArrayList<>();
    private final List<DispatchedAttachment> dispatchedSourceAttachments = new CopyOnWriteArrayList<>();
    private final List<DispatchedFragment> dispatchedFragments = new CopyOnWriteArrayList<>();
    private final List<String> messageIdsToClean = new ArrayList<>();
    private Object originalJmsManager;
    private Boolean originalDeletePayloadOnSuccess;
    private Boolean originalEArchiveActive;
    private String originalAttachmentStorageLocation;
    private String originalAttachmentTemporaryStorageLocation;
    private String sourceMessageId;

    private record DispatchedAttachment(String contentType, byte[] content) {
    }

    private record DispatchedFragment(String messageContentType, byte[] message, byte[] attachmentContent) {
    }

    @BeforeEach
    public void setUp() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("compressPayloads=\"false\"", "compressPayloads=\"true\"");
        toReplace.put("<reliability name=\"AS4Reliability\" nonRepudiation=\"true\"", "<reliability name=\"AS4Reliability\" nonRepudiation=\"false\"");
        uploadPMode(null, PMODE, toReplace);
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);

        originalDeletePayloadOnSuccess = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD);
        originalEArchiveActive = domibusPropertyProvider.getBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);
        originalAttachmentTemporaryStorageLocation = domibusPropertyProvider.getProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION);
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, payloadStorageDirectory.toString());
        domibusPropertyProvider.setProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION, temporaryStorageDirectory.toString());
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, false);
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, false);

        originalJmsManager = itTestsService.getOriginalJmsManager();
        itTestsService.setJmsManager(createJmsManagerThatRecordsQueuedMessages());
        sourceMessageId = "SplitAndJoinCompressionIT-" + UUID.randomUUID() + "@domibus.eu";
        messageIdsToClean.add(sourceMessageId);
        recordDispatchedMessages();
    }

    @AfterEach
    public void tearDown() {
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        deleteSplitAndJoinMessages();
        Mockito.reset(mshDispatcher, reliabilityChecker);
        itTestsService.setJmsManager(originalJmsManager);
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, Boolean.TRUE.equals(originalDeletePayloadOnSuccess));
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, Boolean.TRUE.equals(originalEArchiveActive));
        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, valueOrEmpty(originalAttachmentStorageLocation));
        domibusPropertyProvider.setProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION, valueOrEmpty(originalAttachmentTemporaryStorageLocation));
    }

    @Test
    public void sendMessage_whenLegCompressesPayloadsAndSplitsMessage_sendsOriginalPayloadWithoutCompression() throws Exception {
        // given
        submitLargeMessage();

        // when
        sendSourceMessageAndFragments();

        // then
        PartInfo sourcePartInfo = findSinglePartInfo(MSHRole.SENDING);
        assertFalse(hasCompressionTypeProperty(sourcePartInfo));
        assertFalse(sourcePartInfo.getCompressed());
        assertEquals(1, dispatchedSourceAttachments.size(), "the source message is dispatched once, with one attachment");
        assertEquals(XML_MIME_TYPE, dispatchedSourceAttachments.get(0).contentType());
        assertArrayEquals(LARGE_XML_PAYLOAD, dispatchedSourceAttachments.get(0).content());
        assertTrue(containsOriginalPayload(concatenateFragmentAttachments()), "the fragments carry the original payload");
    }

    @Test
    public void rejoinSourceMessage_whenLegCompressesPayloadsAndMessageIsSplit_storesOriginalPayloadWithoutCompression() throws Exception {
        // given
        submitLargeMessage();
        sendSourceMessageAndFragments();
        deleteSplitAndJoinMessages();
        queuedMessages.clear();
        receiveFragments();

        // when
        rejoinReceivedFragments();

        // then
        PartInfo receivedPartInfo = findSinglePartInfo(MSHRole.RECEIVING);
        assertFalse(hasCompressionTypeProperty(receivedPartInfo));
        assertFalse(receivedPartInfo.getCompressed());
        assertArrayEquals(LARGE_XML_PAYLOAD, readContent(receivedPartInfo));
    }

    private void submitLargeMessage() throws Exception {
        Collection<Submission.TypedProperty> payloadProperties = new ArrayList<>();
        payloadProperties.add(new Submission.TypedProperty(MIME_TYPE_PROPERTY, XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(LARGE_XML_PAYLOAD, XML_MIME_TYPE));
        Submission submission = submissionUtil.createSubmission(sourceMessageId);
        submission.getPayloads().clear();
        submission.addPayload(new Submission.Payload(SubmissionUtil.PAYLOAD_ID, dataHandler, payloadProperties, false, null, null));
        MessageSubmitResult submitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        assertNotNull(submitResult.getMessageEntityId(), "precondition: the source message is stored");
    }

    private void sendSourceMessageAndFragments() {
        UserMessage sourceMessage = userMessageDao.findByMessageId(sourceMessageId, MSHRole.SENDING);
        sendMessage(sourceMessage);
        awaitSourceMessageSplit();
        List<UserMessage> fragments = userMessageDao.findUserMessageByGroupId(sourceMessageId, MSHRole.SENDING);
        assertEquals(FRAGMENT_COUNT, fragments.size(), "precondition: the source message is split in fragments");
        fragments.forEach(fragment -> messageIdsToClean.add(fragment.getMessageId()));
        fragments.forEach(this::sendMessage);
        awaitFragmentsAcknowledged(fragments);
        assertEquals(FRAGMENT_COUNT, dispatchedFragments.size(), "precondition: each fragment is dispatched once");
    }

    private void awaitSourceMessageSplit() {
        await().pollInSameThread().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            MessageGroupEntity messageGroup = messageGroupDao.findByGroupId(sourceMessageId);
            assertNotNull(messageGroup, "the source message is split");
            assertEquals(Long.valueOf(FRAGMENT_COUNT), messageGroup.getFragmentCount(), "the source message is split in fragments");
        });
    }

    private void awaitFragmentsAcknowledged(List<UserMessage> fragments) {
        await().pollInSameThread().atMost(Duration.ofSeconds(60)).untilAsserted(() -> fragments.forEach(fragment -> assertEquals(
                MessageStatus.ACKNOWLEDGED, userMessageLogDao.findByEntityId(fragment.getEntityId()).getMessageStatus(), "the fragment is sent")));
    }

    private void sendMessage(UserMessage userMessage) {
        messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage(DomainService.DEFAULT_DOMAIN.getCode(),
                Long.toString(userMessage.getEntityId()), userMessage.getMessageId()));
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    }

    private void recordDispatchedMessages() throws Exception {
        Mockito.doAnswer(invocation -> {
            SOAPMessage sourceSoapMessage = invocation.getArgument(1);
            recordSourceAttachments(sourceSoapMessage);
            splitSourceMessage(invocation.getArgument(0), sourceSoapMessage);
            return null;
        }).when(mshDispatcher).dispatchLocal(ArgumentMatchers.any(UserMessage.class), ArgumentMatchers.any(SOAPMessage.class), ArgumentMatchers.any());
        Mockito.when(mshDispatcher.dispatch(ArgumentMatchers.isA(SOAPMessage.class), ArgumentMatchers.anyString(), ArgumentMatchers.anyBoolean(),
                        ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> {
                    recordFragment(invocation.getArgument(0));
                    return soapSampleUtil.createSOAPMessage("validAS4Response.xml", UUID.randomUUID().toString());
                });
        Mockito.when(reliabilityChecker.check(ArgumentMatchers.isA(SOAPMessage.class), ArgumentMatchers.isA(SOAPMessage.class),
                        ArgumentMatchers.isA(ResponseResult.class), ArgumentMatchers.isA(Reliability.class)))
                .thenReturn(ReliabilityChecker.CheckResult.OK);
    }

    private void recordSourceAttachments(SOAPMessage sourceSoapMessage) throws Exception {
        Iterator<AttachmentPart> attachments = sourceSoapMessage.getAttachments();
        while (attachments.hasNext()) {
            AttachmentPart attachment = attachments.next();
            try (InputStream inputStream = attachment.getDataHandler().getInputStream()) {
                dispatchedSourceAttachments.add(new DispatchedAttachment(attachment.getContentType(), IOUtils.toByteArray(inputStream)));
            }
        }
    }

    private void splitSourceMessage(UserMessage sourceMessage, SOAPMessage sourceSoapMessage) throws Exception {
        sourceSoapMessage.saveChanges();
        String contentType = sourceSoapMessage.getMimeHeaders().getHeader("Content-Type")[0];
        Path sourceFile = Files.createTempFile("split-and-join-compression-", ".mime");
        try (OutputStream outputStream = Files.newOutputStream(sourceFile)) {
            sourceSoapMessage.writeTo(outputStream);
        }
        try {
            splitAndJoinService.createUserFragmentsFromSourceFile(sourceFile.toString(), sourceSoapMessage, sourceMessage, contentType, false, ProcessingType.PUSH);
        } finally {
            Files.deleteIfExists(sourceFile);
        }
    }

    private void recordFragment(SOAPMessage fragmentSoapMessage) throws Exception {
        fragmentSoapMessage.saveChanges();
        String contentType = fragmentSoapMessage.getMimeHeaders().getHeader("Content-Type")[0];
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        fragmentSoapMessage.writeTo(message);
        AttachmentPart attachment = fragmentSoapMessage.getAttachments().next();
        try (InputStream inputStream = attachment.getDataHandler().getInputStream()) {
            dispatchedFragments.add(new DispatchedFragment(contentType, message.toByteArray(), IOUtils.toByteArray(inputStream)));
        }
    }

    private byte[] concatenateFragmentAttachments() throws Exception {
        ByteArrayOutputStream concatenated = new ByteArrayOutputStream();
        for (DispatchedFragment fragment : dispatchedFragments) {
            concatenated.write(fragment.attachmentContent());
        }
        return concatenated.toByteArray();
    }

    private boolean containsOriginalPayload(byte[] content) {
        String contentAsText = new String(content, StandardCharsets.UTF_8);
        return contentAsText.contains(new String(LARGE_XML_PAYLOAD, StandardCharsets.UTF_8));
    }

    private void receiveFragments() throws Exception {
        for (DispatchedFragment fragment : dispatchedFragments) {
            SOAPMessage fragmentSoapMessage = toReceivedSoapMessage(fragment);
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> invokeMshWebservice(fragmentSoapMessage));
        }
    }

    private SOAPMessage toReceivedSoapMessage(DispatchedFragment fragment) throws Exception {
        MimeHeaders mimeHeaders = new MimeHeaders();
        mimeHeaders.addHeader("Content-Type", fragment.messageContentType());
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL)
                .createMessage(mimeHeaders, new ByteArrayInputStream(fragment.message()));
        String pModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pushTestcase1tc1Action");
        soapMessage.setProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKey);
        soapMessage.setProperty(DomainContextProvider.HEADER_DOMIBUS_DOMAIN, DomainService.DEFAULT_DOMAIN.getCode());
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);
        return soapMessage;
    }

    private void invokeMshWebservice(SOAPMessage soapMessage) {
        try {
            mshWebservice.invoke(soapMessage);
        } catch (Exception e) {
            throw new IllegalStateException("Could not receive the fragment", e);
        }
    }

    private void rejoinReceivedFragments() {
        File sourceMessageFile = splitAndJoinService.rejoinMessageFragments(sourceMessageId);
        splitAndJoinService.rejoinSourceMessage(sourceMessageId, sourceMessageFile.getAbsolutePath(), BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    }

    private PartInfo findSinglePartInfo(MSHRole mshRole) {
        UserMessage userMessage = userMessageDao.findByMessageId(sourceMessageId, mshRole);
        assertNotNull(userMessage, "precondition: the source message is stored");
        List<PartInfo> partInfos = partInfoService.findPartInfo(userMessage);
        assertEquals(1, partInfos.size(), "precondition: the source message has one payload");
        return partInfos.get(0);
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

    private byte[] readContent(PartInfo partInfo) throws Exception {
        try (InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
            return IOUtils.toByteArray(inputStream);
        }
    }

    private void deleteSplitAndJoinMessages() {
        MessageGroupEntity messageGroup = messageGroupDao.findByGroupIdWithMessageHeader(sourceMessageId);
        if (messageGroup != null) {
            deleteMessageGroup(messageGroup);
        }
        for (String messageId : messageIdsToClean) {
            itTestsService.deleteAllMessages(messageId);
        }
    }

    private void deleteMessageGroup(MessageGroupEntity messageGroup) {
        Long messageGroupEntityId = messageGroup.getEntityId();
        Long messageHeaderEntityId = messageGroup.getMessageHeaderEntity().getEntityId();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            em.createQuery("delete from MessageFragmentEntity mf where mf.group.entityId = :GROUP_ID")
                    .setParameter("GROUP_ID", messageGroupEntityId)
                    .executeUpdate();
            em.createQuery("delete from MessageGroupEntity gr where gr.entityId = :GROUP_ID")
                    .setParameter("GROUP_ID", messageGroupEntityId)
                    .executeUpdate();
            em.createQuery("delete from MessageHeaderEntity mh where mh.entityId = :HEADER_ID")
                    .setParameter("HEADER_ID", messageHeaderEntityId)
                    .executeUpdate();
        });
    }

    private JMSManagerImpl createJmsManagerThatRecordsQueuedMessages() {
        return new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                queuedMessages.add(message);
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
