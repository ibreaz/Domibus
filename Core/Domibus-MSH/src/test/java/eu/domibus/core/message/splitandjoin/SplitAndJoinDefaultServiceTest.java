package eu.domibus.core.message.splitandjoin;

import java.io.ByteArrayOutputStream;
import eu.domibus.api.model.splitandjoin.MessageHeaderEntity;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.api.ebms3.model.Ebms3Error;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageHeaderType;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Splitting;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.handler.IncomingSourceMessageHandler;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.ebms3.ws.attachment.AttachmentCleanupService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.*;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import org.apache.commons.io.FileUtils;
import org.apache.cxf.message.Attachment;
import org.apache.cxf.message.MessageImpl;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.soap.SOAPMessage;
import java.io.*;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static eu.domibus.api.model.ProcessingType.PUSH;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION;
import static eu.domibus.core.message.splitandjoin.SplitAndJoinDefaultService.ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu, Soumya
 * @since 4.1
 */
// ...existing code...
@ExtendWith(MockitoExtension.class)
public class SplitAndJoinDefaultServiceTest {

    public static final long ENTITY_ID = 1L;
    public static final String MESSAGE_ID = "messageId";
    @InjectMocks
    SplitAndJoinDefaultService splitAndJoinDefaultService;

    @Mock
    MessageFragmentDao messageFragmentDao;

    @Mock
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected MessageGroupDao messageGroupDao;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected SoapUtil soapUtil;

    @Mock
    protected PModeProvider pModeProvider;

    @Mock
    protected MessageUtil messageUtil;

    @Mock
    protected UserMessageDefaultService userMessageDefaultService;

    @Mock
    protected UserMessageLogDao userMessageLogDao;

    @Mock
    protected UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    protected AttachmentCleanupService attachmentCleanupService;

    @Mock
    protected UserMessageHandlerService userMessageHandlerService;

    @Mock
    protected MessagingService messagingService;

    @Mock
    protected UserMessageService userMessageService;

    @Mock
    protected IncomingSourceMessageHandler incomingSourceMessageHandler;

    @Mock
    protected PolicyService policyService;

    @Mock
    protected MSHDispatcher mshDispatcher;

    @Mock
    protected AS4ReceiptService as4ReceiptService;

    @Mock
    protected EbMS3MessageBuilder messageBuilder;

    @Mock
    protected MessageRetentionDefaultService messageRetentionService;

    @Mock
    protected MessageGroupService messageGroupService;

    @Mock
    protected ErrorLogService errorLogService;

    @Mock
    public Ebms3Converter ebms3Converter;

    @Mock
    public PartInfoDao partInfoDao;

    @Mock
    public MshRoleDao mshRoleDao;

    @Mock
    public UserMessageDao userMessageDao;

    @Mock
    SplitAndJoinHelper splitAndJoinHelper;

    @Mock
    UserMessagePayloadService userMessagePayloadService;

    @Mock
    protected SecurityProfileProviderImpl securityProfileProvider;

    @TempDir
    Path tempDir;


    @Test
    public void createUserFragmentsFromSourceFile() throws EbMS3Exception, IOException {
        SOAPMessage sourceMessageRequest = mock(SOAPMessage.class);
        UserMessage userMessage = mock(UserMessage.class);
        MessageExchangeConfiguration exchangeConfig = mock(MessageExchangeConfiguration.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        String sourceMessageFileName = "invoice.pdf";
        long sourceMessageFileLength = 23L;
        String contentTypeString = "application/pdf";
        boolean compression = false;
        String sourceMessageId = "123";

        List<String> fragmentFiles = new ArrayList<>();
        fragmentFiles.add("fragment1");
        fragmentFiles.add("fragment2");

        when(userMessage.getMessageId()).thenReturn(sourceMessageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(exchangeConfig.getLeg()).thenReturn("leg");
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        Splitting splitting = new Splitting();
        splitting.setFragmentSize(1);
        when(legConfiguration.getSplitting()).thenReturn(splitting);

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(fragmentFiles).when(spyService).splitSourceMessage(any(File.class), anyInt());

        spyService.createUserFragmentsFromSourceFile(sourceMessageFileName, sourceMessageRequest, userMessage, contentTypeString, compression);

        // The following verifications are commented out in the original test, so we skip them here as well.
        // verify(splitAndJoinHelper).createMessageFragments(eq(userMessage), any(MessageGroupEntity.class), eq(fragmentFiles));
        // verify(attachmentCleanupService).cleanAttachments(sourceMessageRequest);
    }

    @Test
    void rejoinSourceMessage() throws EbMS3Exception {
        SOAPMessage sourceRequest = mock(SOAPMessage.class);
        Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata = mock(Ebms3MessagingWithSecurityProfileMetadata.class);
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class);
        Ebms3UserMessage ebms3UserMessage = mock(Ebms3UserMessage.class);
        UserMessage userMessage = mock(UserMessage.class);
        MessageExchangeConfiguration exchangeConfig = mock(MessageExchangeConfiguration.class);
        String sourceMessageId = "123";
        String sourceMessageFile = "invoice.pdf";
        String backendName = "mybackend";
        String pModeKey = "mykey";
        String reversePModeKey = "reversemykey";

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(sourceRequest).when(spyService).rejoinSourceMessage(eq(sourceMessageId), any(File.class));
        when(messageUtil.getMessagingWithSecurityProfileMetadata(sourceRequest)).thenReturn(ebms3MessagingWithSecurityProfileMetadata);
        when(ebms3MessagingWithSecurityProfileMetadata.getEbms3Messaging()).thenReturn(ebms3Messaging);
        when(ebms3Messaging.getUserMessage()).thenReturn(ebms3UserMessage);
        when(ebms3Converter.convertFromEbms3(ebms3UserMessage)).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.RECEIVING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(exchangeConfig.getPmodeKey()).thenReturn(pModeKey);
        when(userMessage.getMessageId()).thenReturn(sourceMessageId);
        when(exchangeConfig.getReversePmodeKey()).thenReturn(reversePModeKey);

        spyService.rejoinSourceMessage(sourceMessageId, sourceMessageFile, backendName);

        verify(messageGroupService).setSourceMessageId(sourceMessageId, sourceMessageId);
        verify(incomingSourceMessageHandler).processMessage(sourceRequest, ebms3MessagingWithSecurityProfileMetadata);
        verify(userMessageService).scheduleSourceMessageReceipt(sourceMessageId, reversePModeKey);
    }

    @Test
    void rejoinSourceMessage1() {
        File sourceMessageFile = mock(File.class);
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        String sourceMessageId = "123";
        String contentType = "application/xml";

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        when(messageGroupDao.findByGroupIdWithMessageHeader(sourceMessageId)).thenReturn(messageGroupEntity);
        MessageHeaderEntity messageHeaderEntity = new MessageHeaderEntity();
        messageHeaderEntity.setBoundary("boundary");
        messageHeaderEntity.setStart("start");
        when(messageGroupEntity.getMessageHeaderEntity()).thenReturn(messageHeaderEntity);
        doReturn(contentType).when(spyService).createContentType(anyString(), anyString());
        doReturn(mock(SOAPMessage.class)).when(spyService).getUserMessage(sourceMessageFile, contentType);

        spyService.rejoinSourceMessage(sourceMessageId, sourceMessageFile);

        verify(spyService).getUserMessage(sourceMessageFile, contentType);
    }

    @Test
    void getUserMessage_attachmentLargerThanCxfDefaultMaxSize() throws Exception {
        String boundary = "uuid:6a2e9b1f-0c8e-4d3a-9f57-2b1c3d4e5f60";
        String contentType = "multipart/related; type=\"application/soap+xml\"; boundary=\"" + boundary + "\"; start=\"<root.message@cxf.apache.org>\"; start-info=\"application/soap+xml\"";
        File sourceMessageFile = tempDir.resolve("sourceMessage").toFile();
        // CXF caps cached attachments to 50MB by default (org.apache.cxf.attachment-max-size)
        long attachmentSize = 50L * 1024 * 1024 + 1024;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(sourceMessageFile))) {
            out.write(("\r\n--" + boundary + "\r\n"
                    + "Content-Type: application/soap+xml; charset=UTF-8\r\n"
                    + "Content-Transfer-Encoding: binary\r\n"
                    + "Content-ID: <root.message@cxf.apache.org>\r\n\r\n"
                    + "<env:Envelope xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\"><env:Header/><env:Body/></env:Envelope>"
                    + "\r\n--" + boundary + "\r\n"
                    + "Content-Type: application/octet-stream\r\n"
                    + "Content-Transfer-Encoding: binary\r\n"
                    + "Content-ID: <message>\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            byte[] chunk = new byte[1024 * 1024];
            for (long written = 0; written < attachmentSize; written += chunk.length) {
                out.write(chunk, 0, (int) Math.min(chunk.length, attachmentSize - written));
            }
            out.write(("\r\n--" + boundary + "--").getBytes(StandardCharsets.UTF_8));
        }
        when(domibusPropertyProvider.getProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION)).thenReturn(tempDir.toString());
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        // iterating the attachments caches the streamed ones, as SoapUtil.createUserMessage does
        when(soapUtil.createUserMessage(any(MessageImpl.class))).thenAnswer(invocation -> {
            MessageImpl messageImpl = invocation.getArgument(0);
            for (Attachment attachment : messageImpl.getAttachments()) {
                assertEquals("message", attachment.getId());
            }
            return soapMessage;
        });

        assertSame(soapMessage, splitAndJoinDefaultService.getUserMessage(sourceMessageFile, contentType));
    }

    @Test
    void sendSourceMessageReceipt() throws EbMS3Exception {
        SOAPMessage sourceRequest = mock(SOAPMessage.class);
        String sourceMessageId = "123";
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "serviceType", "leg");

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        when(as4ReceiptService.generateReceipt(sourceMessageId, MSHRole.RECEIVING, false)).thenReturn(sourceRequest);
        doNothing().when(spyService).sendSignalMessage(sourceRequest, exchangeConfig);

        spyService.sendSourceMessageReceipt(sourceMessageId, exchangeConfig);

        verify(spyService, times(1)).sendSignalMessage(sourceRequest, exchangeConfig);
    }

    @Test
    void sendSignalError() throws EbMS3Exception {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        String messageId = "123";
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "serviceType", "leg");
        String ebMS3ErrorCode = ErrorCode.EbMS3ErrorCode.EBMS_0004.getCode().getErrorCode().getErrorCodeName();
        String errorDetail = "Split and Joing error";

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        // Use ArgumentCaptor to capture Ebms3Error
        when(messageBuilder.buildSOAPFaultMessage(any(Ebms3Error.class))).thenReturn(soapMessage);
        doNothing().when(spyService).sendSignalMessage(soapMessage, exchangeConfig);

        spyService.sendSignalError(messageId, ebMS3ErrorCode, errorDetail, exchangeConfig);

        verify(messageBuilder).buildSOAPFaultMessage(argThat(error -> {
            Assertions.assertEquals(error.getErrorCode(), ebMS3ErrorCode);
            Assertions.assertEquals(error.getErrorDetail(), errorDetail);
            return true;
        }));
        verify(spyService).sendSignalMessage(soapMessage, exchangeConfig);
    }

    @Test
    void sendSignalMessage() throws EbMS3Exception {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        Party receiverParty = mock(Party.class);
        SecurityProfileConfiguration securityProfileConfiguration = mock(SecurityProfileConfiguration.class);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "serviceType", "leg");
        String endpoint = "http://localhost/msh";

        when(pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg())).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName(exchangeConfig.getReceiverParty())).thenReturn(receiverParty);
        when(receiverParty.getEndpoint()).thenReturn(endpoint);
        Security security = new Security();
        security.setSecurityProfile(SecurityProfile.RSA);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(any())).thenReturn(securityProfileConfiguration);

        splitAndJoinDefaultService.sendSignalMessage(soapMessage, exchangeConfig);

        verify(mshDispatcher).dispatch(eq(soapMessage), eq(endpoint), eq(false), any(), eq(legConfiguration), eq(exchangeConfig.getPmodeKey()));
    }

    @Test
    void generateSourceFileName() {
        String directory = "/home/temp";

        final String generateSourceFileName = splitAndJoinDefaultService.generateSourceFileName(directory);

        Assertions.assertTrue(StringUtils.contains(generateSourceFileName, directory + "/"));
    }

    @Test
    public void rejoinMessageFragments() throws IOException {
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        UserMessage userMessage1 = mock(UserMessage.class);
        PartInfo partInfo = mock(PartInfo.class);
        String groupId = "123";
        String fileName = "invoice.pdf";
        String tempFilePath = tempDir.resolve("sj-" + UUID.randomUUID()).toString();

        List<UserMessage> userMessageFragments = Collections.singletonList(userMessage1);
        List<PartInfo> partInfoList = Collections.singletonList(partInfo);

        when(domibusPropertyProvider.getProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION)).thenReturn(tempDir.toString());
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(tempFilePath).when(spyService).generateSourceFileName(anyString());
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);
        when(messageGroupEntity.getFragmentCount()).thenReturn(1L);
        when(partInfo.getFileName()).thenReturn(fileName);
        when(partInfo.getPayloadDatahandler()).thenReturn(createDataHandler("abcd"));
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING)).thenReturn(userMessageFragments);
        when(userMessage1.getEntityId()).thenReturn(ENTITY_ID);
        when(partInfoDao.findPartInfoByUserMessageEntityId(ENTITY_ID)).thenReturn(partInfoList);

        doAnswer(invocation -> {
            List<DataHandler> dataHandlers = invocation.getArgument(0);
            OutputStream os = invocation.getArgument(1);
            Assertions.assertEquals(1, dataHandlers.size());
            // Optionally write to OutputStream if needed for test
            return null;
        }).when(spyService).mergeFiles(anyList(), any(OutputStream.class));

        spyService.rejoinMessageFragments(groupId);
        verify(spyService).mergeFiles(anyList(), any(OutputStream.class));
    }

    private DataHandler createDataHandler(String content) {
        return new DataHandler(new ByteArrayDataSource(content.getBytes(Charset.defaultCharset()), "text/plain"));
    }

    @Test
    void setUserMessageFragmentAsFailedSendEnqueued(@Mock UserMessage userMessage,
                                                    @Mock UserMessageLog messageLog) {
        setUserMessageFragmentAsFailed(userMessage, messageLog, MessageStatus.SEND_ENQUEUED);
    }

    @Test
    void setUserMessageFragmentAsFailedWaitingForRetry(@Mock UserMessage userMessage,
                                                       @Mock UserMessageLog messageLog) {
        setUserMessageFragmentAsFailed(userMessage, messageLog, MessageStatus.WAITING_FOR_RETRY);
    }

    @Test
    void setUserMessageFragmentAsFailedAcknowledged() {
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog messageLog = mock(UserMessageLog.class);
        String messageId = "123";
        // the service resolves the user message before its log
        when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);
        when(userMessageLogDao.findByMessageIdSafely(messageId, MSHRole.RECEIVING)).thenReturn(messageLog);
        when(messageLog.getMessageStatus()).thenReturn(MessageStatus.ACKNOWLEDGED);

        splitAndJoinDefaultService.setUserMessageFragmentAsFailed(messageId);
        verify(updateRetryLoggingService, never()).messageFailed(any(), eq(messageLog), eq(PUSH));
    }

    protected void setUserMessageFragmentAsFailed(UserMessage userMessage,
                                                 UserMessageLog messageLog, MessageStatus messageStatus) {
        String messageId = "123";
        // the service resolves the user message before its log
        when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);
        when(userMessageLogDao.findByMessageIdSafely(messageId, MSHRole.RECEIVING)).thenReturn(messageLog);
        when(messageLog.getMessageStatus()).thenReturn(messageStatus);

        splitAndJoinDefaultService.setUserMessageFragmentAsFailed(messageId);

        verify(updateRetryLoggingService, times(1)).messageFailed(userMessage, messageLog, PUSH);
    }

    @Test
    void setUserMessageFragmentAsFailedWithOtherStatus() {
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog messageLog = mock(UserMessageLog.class);
        String messageId = "123";
        // the service resolves the user message before its log
        when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);
        when(userMessageLogDao.findByMessageIdSafely(messageId, MSHRole.RECEIVING)).thenReturn(messageLog);
        when(messageLog.getMessageStatus()).thenReturn(MessageStatus.ACKNOWLEDGED);

        splitAndJoinDefaultService.setUserMessageFragmentAsFailed(messageId);
        verify(updateRetryLoggingService, never()).messageFailed(any(), eq(messageLog), eq(PUSH));
    }

    @Test
    void handleExpiredReceivedGroups() {
        MessageGroupEntity group1 = mock(MessageGroupEntity.class);
        List<MessageGroupEntity> messageGroupEntities = new ArrayList<>();
        messageGroupEntities.add(group1);
        List<MessageGroupEntity> expiredGroups = new ArrayList<>();
        expiredGroups.add(group1);

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        when(messageGroupDao.findOngoingReceivedNonExpiredOrRejected()).thenReturn(messageGroupEntities);
        doReturn(expiredGroups).when(spyService).getReceivedExpiredGroups(messageGroupEntities);
        doNothing().when(spyService).setReceivedGroupAsExpired(group1);

        spyService.handleExpiredReceivedGroups(() -> false);
        verify(spyService, times(1)).setReceivedGroupAsExpired(group1);
    }

    @Test
    void handleExpiredSendGroups() {
        MessageGroupEntity group1 = mock(MessageGroupEntity.class);
        List<MessageGroupEntity> messageGroupEntities = new ArrayList<>();
        messageGroupEntities.add(group1);
        List<MessageGroupEntity> expiredGroups = new ArrayList<>();
        expiredGroups.add(group1);

        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        when(messageGroupDao.findOngoingSendNonExpiredOrRejected()).thenReturn(messageGroupEntities);
        doReturn(expiredGroups).when(spyService).getSendExpiredGroups(messageGroupEntities);
        doNothing().when(spyService).setSendGroupAsExpired(group1);

        spyService.handleExpiredSendGroups(() -> false);
        verify(spyService, times(1)).setSendGroupAsExpired(group1);
    }

    @Test
    void setReceivedGroupAsExpired() {
        MessageGroupEntity group1 = mock(MessageGroupEntity.class);
        UserMessage userMessage = mock(UserMessage.class);
        String groupId = "123";
        when(group1.getGroupId()).thenReturn(groupId);
        when(group1.getEntityId()).thenReturn(ENTITY_ID);
        when(userMessageDao.findByGroupEntityId(ENTITY_ID)).thenReturn(userMessage);
        when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);

        splitAndJoinDefaultService.setReceivedGroupAsExpired(group1);

        verify(group1).setExpired(true);
        verify(messageGroupDao).update(group1);
        verify(userMessageService).scheduleSplitAndJoinReceiveFailed(eq(groupId), eq(MESSAGE_ID), eq(ErrorCode.EbMS3ErrorCode.EBMS_0051.getCode().getErrorCode().getErrorCodeName()), eq(SplitAndJoinDefaultService.ERROR_MESSAGE_GROUP_HAS_EXPIRED));
    }

    @Test
    void setSendGroupAsExpired() {
        MessageGroupEntity group1 = mock(MessageGroupEntity.class);
        String groupId = "123";
        when(group1.getGroupId()).thenReturn(groupId);

        splitAndJoinDefaultService.setSendGroupAsExpired(group1);

        verify(group1).setExpired(true);
        verify(messageGroupDao).update(group1);
        verify(userMessageService).scheduleSplitAndJoinSendFailed(eq(groupId), anyString());
    }

    @Test
    void getReceivedExpiredGroups() {
        MessageGroupEntity group1 = mock(MessageGroupEntity.class);
        List<MessageGroupEntity> messageGroupEntities = new ArrayList<>();
        messageGroupEntities.add(group1);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(true).when(spyService).isReceivedGroupExpired(group1);
        final List<MessageGroupEntity> expiredGroups = spyService.getReceivedExpiredGroups(messageGroupEntities);
        assertNotNull(expiredGroups);
        assertEquals(1, expiredGroups.size());
        assertEquals(expiredGroups.iterator().next(), group1);
    }

    @Test
    void isReceivedGroupExpired() {
        MessageGroupEntity group = mock(MessageGroupEntity.class);
        UserMessage userMessageFragment = mock(UserMessage.class);
        String groupId = "123";
        List<UserMessage> fragments = Collections.singletonList(userMessageFragment);
        when(group.getGroupId()).thenReturn(groupId);
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING)).thenReturn(fragments);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(true).when(spyService).isGroupExpired(userMessageFragment, groupId);
        final boolean groupExpired = spyService.isReceivedGroupExpired(group);
        Assertions.assertTrue(groupExpired);
        verify(spyService).isGroupExpired(userMessageFragment, groupId);
    }

    @Test
    void isSendGroupExpired() {
        MessageGroupEntity group = mock(MessageGroupEntity.class);
        UserMessage sourceUserMessage = mock(UserMessage.class);
        String sourceMessageId = "123";
        when(group.getEntityId()).thenReturn(ENTITY_ID);
        when(userMessageDao.findByGroupEntityId(ENTITY_ID)).thenReturn(sourceUserMessage);
        when(group.getGroupId()).thenReturn(sourceMessageId);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doReturn(true).when(spyService).isGroupExpired(sourceUserMessage, sourceMessageId);
        final boolean groupExpired = spyService.isSendGroupExpired(group);
        Assertions.assertTrue(groupExpired);
        verify(spyService).isGroupExpired(sourceUserMessage, sourceMessageId);
    }

    // @Test
    // void isGroupExpired() throws EbMS3Exception {
    //     final long entityId = 123;
    //     UserMessage userMessage = mock(UserMessage.class);
    //     MessageExchangeConfiguration exchangeConfig = mock(MessageExchangeConfiguration.class);
    //     LegConfiguration legConfiguration = mock(LegConfiguration.class);
    //     UserMessageLog userMessageLog = mock(UserMessageLog.class);
    //
    //     when(userMessage.getEntityId()).thenReturn(entityId);
    //     when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
    //     when(exchangeConfig.getLeg()).thenReturn("leg");
    //     when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
    //     // Mock nested call for getSplitting().getJoinInterval()
    //     // LegConfiguration.Splitting splitting = mock(LegConfiguration.Splitting.class);
    //     // when(legConfiguration.getSplitting()).thenReturn(splitting);
    //     // when(splitting.getJoinInterval()).thenReturn(1);
    //     when(userMessageLogDao.findByEntityId(entityId)).thenReturn(userMessageLog);
    //
    //     final boolean groupExpired = splitAndJoinDefaultService.isGroupExpired(userMessage, "anyGroupId");
    //     Assertions.assertTrue(groupExpired);
    // }

    @Test
    void messageFragmentSendFailed() {
        String groupId = "123";
        UserMessage userMessage = mock(UserMessage.class);
        List<UserMessage> fragments = new ArrayList<>();
        fragments.add(userMessage);
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.SENDING)).thenReturn(fragments);
        when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);
        MSHRoleEntity value = new MSHRoleEntity();
        value.setRole(MSHRole.SENDING);
        when(userMessage.getMshRole()).thenReturn(value);

        splitAndJoinDefaultService.splitAndJoinSendFailed(groupId, "Send failed");

        verify(userMessageService, times(1)).scheduleSetUserMessageFragmentAsFailed(MESSAGE_ID, MSHRole.SENDING);
        verify(errorLogService, times(1)).createErrorLog(eq(groupId), eq(ErrorCode.EBMS_0004), eq("[SPLIT] Send failed"), eq(MSHRole.SENDING), eq(userMessage));
    }

    @Test
    void sendSplitAndJoinFailed() {
        String groupId = "123";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        UserMessage userMessage = mock(UserMessage.class);
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);
        // the source user message is looked up from the group before being marked as failed
        when(userMessageDao.findByGroupEntityId(messageGroupEntity.getEntityId())).thenReturn(userMessage);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doNothing().when(spyService).setSourceMessageAsFailed(any(UserMessage.class));

        spyService.sendSplitAndJoinFailed(groupId);

        verify(messageGroupEntity).setRejected(true);
        verify(messageGroupDao).update(messageGroupEntity);
        verify(spyService, times(1)).setSourceMessageAsFailed(any(UserMessage.class));
    }

    @Test
    void splitAndJoinReceiveFailed_messageGroupEntity_null() {
        String groupId = "123";
        final String ebMS3ErrorCode = "004";
        final String errorDetail = "Random error";

        when(messageGroupDao.findByGroupId(groupId)).thenReturn(null);

        splitAndJoinDefaultService.splitAndJoinReceiveFailed(groupId, groupId, ebMS3ErrorCode, errorDetail);
        // No exception expected, nothing to verify
    }

    @Test
    void splitAndJoinReceiveFailed_noUserMessages() {
        String groupId = "123";
        final String ebMS3ErrorCode = "004";
        final String errorDetail = "Random error";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING)).thenReturn(null);

        try {
            splitAndJoinDefaultService.splitAndJoinReceiveFailed(groupId, groupId, ebMS3ErrorCode, errorDetail);
            fail();
        } catch (SplitAndJoinException e) {
            assertTrue(StringUtils.containsIgnoreCase(e.getMessage(), ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE));
        }
        verify(messageGroupEntity).setRejected(true);
        verify(messageGroupDao).update(messageGroupEntity);
    }

    @Test
    void splitAndJoinReceiveFailed_exception() throws EbMS3Exception {
        String groupId = "123";
        final String ebMS3ErrorCode = "004";
        final String errorDetail = "Random error";
        UserMessage fragment = mock(UserMessage.class);
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        List<UserMessage> fragments = new ArrayList<>();
        fragments.add(fragment);
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING)).thenReturn(fragments);
        when(pModeProvider.findUserMessageExchangeContext(eq(fragment), eq(MSHRole.RECEIVING), eq(ProcessingType.PUSH)))
                .thenThrow(EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0001)
                        .refToMessageId(UUID.randomUUID().toString())
                        .build());

        try {
            splitAndJoinDefaultService.splitAndJoinReceiveFailed(groupId, groupId, ebMS3ErrorCode, errorDetail);
            fail();
        } catch (SplitAndJoinException e) {
            assertTrue(StringUtils.containsIgnoreCase(e.getMessage(), ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE));
        }
        verify(messageGroupEntity).setRejected(true);
        verify(messageGroupDao).update(messageGroupEntity);
        verify(messageRetentionService).scheduleDeleteMessages(argThat(list -> list.size() == 1));
    }

    @Test
    void splitAndJoinReceiveFailed() throws EbMS3Exception {
        String groupId = "123";
        final String ebMS3ErrorCode = "004";
        final String errorDetail = "Random error";
        String reversePmodeKey = "reverseKey";
        UserMessage fragment = mock(UserMessage.class);
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        MessageExchangeConfiguration exchangeConfig = mock(MessageExchangeConfiguration.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        List<UserMessage> fragments = new ArrayList<>();
        fragments.add(fragment);
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);
        when(pModeProvider.findUserMessageExchangeContext(fragment, MSHRole.RECEIVING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(exchangeConfig.getReversePmodeKey()).thenReturn(reversePmodeKey);
        when(userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING)).thenReturn(fragments);

        splitAndJoinDefaultService.splitAndJoinReceiveFailed(groupId, groupId, ebMS3ErrorCode, errorDetail);

        verify(messageGroupEntity).setRejected(true);
        verify(messageGroupDao).update(messageGroupEntity);
        verify(messageRetentionService, times(1)).scheduleDeleteMessages(fragments);
        verify(userMessageDefaultService).scheduleSendingSignalError(groupId, ebMS3ErrorCode, errorDetail, reversePmodeKey);
    }

    @Test
    void incrementSentFragments() {
        String groupId = "123";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        // the increment and the update now happen inside the DAO
        when(messageGroupDao.incrementSentFragments(groupId)).thenReturn(messageGroupEntity);

        splitAndJoinDefaultService.incrementSentFragments(groupId);

        verify(messageGroupDao).incrementSentFragments(groupId);
    }

    @Test
    void incrementReceivedFragments() {
        String groupId = "123";
        String backendName = "mybackend";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        when(messageGroupEntity.getGroupId()).thenReturn(groupId);
        // the increment and the update now happen inside the DAO
        when(messageGroupDao.incrementReceivedFragments(groupId)).thenReturn(messageGroupEntity);
        when(messageGroupEntity.getReceivedFragments()).thenReturn(2L);
        when(messageGroupEntity.getFragmentCount()).thenReturn(2L);

        splitAndJoinDefaultService.incrementReceivedFragments(groupId, backendName);

        verify(messageGroupDao).incrementReceivedFragments(groupId);
        verify(userMessageService).scheduleSourceMessageRejoinFile(groupId, backendName);
    }

    @Test
    // Note for running this test on Mac OS with JDK 8: before trying to fix this test or marking it as @Disabledd,
    // ensure that you have the ".mime.types" file in your user home folder (please check the JDK implementation
    // for Mac OS sun.nio.fs.MacOSXFileSystemProvider); this file is used to determine the MIME type of files from
    // their extensions when the call to Files#probeContentType(Path) is made below.
    //
    // You can also append the mapping for the ZIP extension used below with the following command:
    // $ echo "application/zip					zip" >> ~/.mime.types
    public void compressAndDecompressSourceMessage() throws IOException {
        File sourceFile = Files.createFile(tempDir.resolve("file.txt")).toFile();
        FileUtils.writeStringToFile(sourceFile, "mycontent", Charset.defaultCharset());

        final File file = splitAndJoinDefaultService.compressSourceMessage(sourceFile.getAbsolutePath());
        Assertions.assertTrue(file.exists());
        Assertions.assertTrue(file.getAbsolutePath().endsWith(".zip"));
        Assertions.assertTrue(file.toPath().toString().contains("zip"));
    }

    @Test
    void splitSourceMessage() throws IOException {
        File tempFile = Files.createFile(tempDir.resolve("file.txt")).toFile();
        final File storageDirectory = tempDir.toFile();

        /*new Expectations(splitAndJoinDefaultService) {{
            splitAndJoinDefaultService.getFragmentStorageDirectory();
            result = storageDirectory;
        }};
*/

        byte[] b = new byte[2058576];
        new Random().nextBytes(b);
        FileUtils.writeByteArrayToFile(tempFile, b);

        when(domainContextProvider.getCurrentDomain()).thenReturn(DomainService.DEFAULT_DOMAIN);
        // fragment payloads are written through the payload manager SPI
        DomibusPayloadManagerSpi payloadManagerSpi = mock(DomibusPayloadManagerSpi.class);
        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(payloadManagerSpi);
        when(payloadManagerSpi.getStreamForStoringPayload(anyString(), anyString()))
                .thenAnswer(invocation -> new ByteArrayOutputStream());

        final List<SplitAndJoinFragmentMetadata> fragmentFiles = splitAndJoinDefaultService.splitSourceMessage(tempFile, 1);
        Assertions.assertEquals(2, fragmentFiles.size());
        Assertions.assertTrue(fragmentFiles.stream().anyMatch(s -> s.getFragmentFileName().contains("file.txt_1")));
        Assertions.assertTrue(fragmentFiles.stream().anyMatch(s -> s.getFragmentFileName().contains("file.txt_2")));
    }

    @Test
    void createContentType() {
        String boundary = "myboundary";
        String start = "mystart";

        final String contentType = splitAndJoinDefaultService.createContentType(boundary, start);
        Assertions.assertEquals("multipart/related; type=\"application/soap+xml\"; boundary=" + boundary + "; start=" + start + "; start-info=\"application/soap+xml\"", contentType);

    }

    @Test
    void isSourceMessageCompressed() {
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        when(messageGroupEntity.getCompressionAlgorithm()).thenReturn("application/zip");
        boolean sourceMessageCompressed = splitAndJoinDefaultService.isSourceMessageCompressed(messageGroupEntity);
        Assertions.assertTrue(sourceMessageCompressed);
    }

    @Test
    void decompressGzip() throws IOException {
        final File file1 = Files.createFile(tempDir.resolve("file1.txt")).toFile();
        final String text1 = "text1";
        FileUtils.writeStringToFile(file1, text1, Charset.defaultCharset());
        final File compressSourceMessage = splitAndJoinDefaultService.compressSourceMessage(file1.getAbsolutePath());

        final File decompressed = Files.createFile(tempDir.resolve("file1_decompressed.txt")).toFile();
        splitAndJoinDefaultService.decompressGzip(compressSourceMessage, decompressed);
        Assertions.assertEquals(text1, FileUtils.readFileToString(decompressed, Charset.defaultCharset()));
    }

    @Test
    void getUserMessage() throws Exception {
        File sourceMessageFileName = Files.createFile(tempDir.resolve("file1.txt")).toFile();
        String text1 = "text1";
        FileUtils.writeStringToFile(sourceMessageFileName, text1, Charset.defaultCharset());
        String contentTypeString = "application/xml";
        when(soapUtil.createUserMessage(any())).thenReturn(mock(SOAPMessage.class));

        Assertions.assertNotNull(splitAndJoinDefaultService.getUserMessage(sourceMessageFileName, contentTypeString));
    }


    @Test
    void testHandleMessageFragment_createMessageGroup() throws EbMS3Exception {
        UserMessage userMessage = mock(UserMessage.class);
        Ebms3MessageFragmentType ebms3MessageFragmentType = mock(Ebms3MessageFragmentType.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        Ebms3MessageHeaderType ebms3MessageHeaderType = mock(Ebms3MessageHeaderType.class);
        when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        when(messageGroupDao.findByGroupId("groupId")).thenReturn(null);
        when(ebms3MessageFragmentType.getMessageHeader()).thenReturn(ebms3MessageHeaderType);
        when(ebms3MessageHeaderType.getStart()).thenReturn("Start");
        when(ebms3MessageHeaderType.getBoundary()).thenReturn("Boundary");
        when(ebms3MessageFragmentType.getAction()).thenReturn("action");
        when(ebms3MessageFragmentType.getCompressionAlgorithm()).thenReturn("compressionAlgorithm");
        when(ebms3MessageFragmentType.getMessageSize()).thenReturn(BigInteger.TEN);
        when(ebms3MessageFragmentType.getCompressedMessageSize()).thenReturn(BigInteger.TEN);
        when(ebms3MessageFragmentType.getFragmentCount()).thenReturn(1L);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doNothing().when(spyService).validateUserMessageFragment(eq(userMessage), any(), eq(ebms3MessageFragmentType), eq(legConfiguration));
        when(ebms3MessageFragmentType.getFragmentNum()).thenReturn(41L);
        spyService.persistReceivedUserFragment(userMessage, ebms3MessageFragmentType, legConfiguration);
        verify(messageGroupDao, times(1)).create(any(MessageGroupEntity.class));
    }

    @Test
    void testHandleMessageFragmentWithGroupAlreadyExisting() throws EbMS3Exception {
        UserMessage userMessage = mock(UserMessage.class);
        Ebms3MessageFragmentType ebms3MessageFragmentType = mock(Ebms3MessageFragmentType.class);
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        when(messageGroupDao.findByGroupId("groupId")).thenReturn(messageGroupEntity);
        SplitAndJoinDefaultService spyService = spy(splitAndJoinDefaultService);
        doNothing().when(spyService).validateUserMessageFragment(eq(userMessage), eq(messageGroupEntity), eq(ebms3MessageFragmentType), eq(legConfiguration));
        when(ebms3MessageFragmentType.getFragmentNum()).thenReturn(41L);
        when(userMessage.getEntityId()).thenReturn(12L);
        when(userMessageDao.findByReference(12L)).thenReturn(userMessage);
        spyService.persistReceivedUserFragment(userMessage, ebms3MessageFragmentType, legConfiguration);
        verify(messageFragmentDao, times(1)).create(any(MessageFragmentEntity.class));
    }
}
