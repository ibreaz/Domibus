package eu.domibus.core.message;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.messaging.MessagingException;
import eu.domibus.api.model.*;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.DomibusStringUtil;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.jms.DispatchMessageCreator;
import eu.domibus.core.message.converter.MessageConverterService;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.handler.MessageSubmitterHelper;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.core.scheduler.ReprogrammableService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import jakarta.activation.DataHandler;
import jakarta.jms.Queue;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES;
import static eu.domibus.core.message.UserMessageDefaultService.MIME_TYPE;
import static eu.domibus.core.message.UserMessageDefaultService.PAYLOAD_NAME;
import static eu.domibus.core.message.UserMessageDefaultService.LOG;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu, Soumya
 * @since 3.3
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "unchecked", "ConstantConditions"})
@ExtendWith(MockitoExtension.class)
public class UserMessageDefaultServiceTest {

    public static final String MESSAGE_ID = "1000";

    @Spy
    @InjectMocks
    UserMessageDefaultService userMessageDefaultService;

    @Mock
    private Queue sendMessageQueue;

    @Mock
    private Queue sendLargeMessageQueue;

    @Mock
    private Queue splitAndJoinQueue;

    @Mock
    private Queue sendPullReceiptQueue;

    @Mock
    private SignalMessageLogDao signalMessageLogDao;

    @Mock
    UserMessageLogDefaultService userMessageLogService;

    @Mock
    private UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    private SignalMessageDao signalMessageDao;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    protected RoutingService routingService;

    @Mock
    protected PartInfoService partInfoService;

    @Mock
    private JMSManager jmsManager;

    @Mock
    DomibusCoreMapper coreMapper;

    @Mock
    MessageConverterService messageConverterService;

    @Mock
    AuditService auditService;

    @Mock
    UserMessagePriorityService userMessagePriorityService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DateUtil dateUtil;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    NonRepudiationService nonRepudiationService;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    MessageCoreMapper messageCoreMapper;

    @Mock
    private ReprogrammableService reprogrammableService;

    @Mock
    private FileServiceUtil fileServiceUtil;

    @Mock
    private DomibusStringUtil domibusStringUtil;

    @Mock
    private MessageExchangeService messageExchangeService;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private PullMessageService pullMessageService;

    @Mock
    private MessageSubmitterHelper messageSubmitterHelper;

    @Test
    void testGetFinalRecipient() {
        final String messageId = "1";
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessage);
        userMessageDefaultService.getFinalRecipient(messageId, MSHRole.SENDING);
        Mockito.verify(userMessageServiceHelper).getFinalRecipientValue(userMessage);
    }

    @Test
    void testGetFinalRecipientWhenNoMessageIsFound() {
        final String messageId = "1";
        Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(null);
        Assertions.assertNull(userMessageDefaultService.getFinalRecipient(messageId, MSHRole.SENDING));
    }

    @Test
    void testFailedMessages() {
        final String finalRecipient = "C4";
        userMessageDefaultService.getFailedMessages(finalRecipient, null);
        Mockito.verify(userMessageLogService).findFailedMessages(finalRecipient, null);
    }

    @Test
    void testGetFailedMessageElapsedTime() {
        final String messageId = "1";
        final Date failedDate = new Date();
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.doReturn(userMessageLog).when(userMessageDefaultService).getFailedMessage(messageId);
        Mockito.when(userMessageLog.getFailed()).thenReturn(failedDate);
        final Long failedMessageElapsedTime = userMessageDefaultService.getFailedMessageElapsedTime(messageId);
        assertNotNull(failedMessageElapsedTime);
    }

    @Test
    void testGetFailedMessageElapsedTimeWhenFailedDateIsNull() {
        final String messageId = "1";
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.doReturn(userMessageLog).when(userMessageDefaultService).getFailedMessage(messageId);
        Mockito.when(userMessageLog.getFailed()).thenReturn(null);
        Assertions.assertThrows(UserMessageException.class,
                () -> userMessageDefaultService.getFailedMessageElapsedTime(messageId));
    }

    @Test
    void testSchedulePullReceiptSending() {
        final String messageId = "1";
        final String pModeKey = "pModeKey";
        userMessageDefaultService.scheduleSendingPullReceipt(messageId, 1L, pModeKey);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(sendPullReceiptQueue));
    }

    @Test
    void testFailedMessageWhenNoMessageIsFound() {
        final String messageId = "1";
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(null);
        Assertions.assertThrows(MessageNotFoundException.class, () -> userMessageDefaultService.getFailedMessage(messageId));
    }

    @Test
    void testFailedMessageWhenStatusIsNotFailed() {
        final String messageId = "1";
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.RECEIVED);
        Assertions.assertThrows(UserMessageException.class,
                () -> userMessageDefaultService.getFailedMessage(messageId));
    }

    @Test
    void testGetFailedMessage() {
        final String messageId = "1";
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.SEND_FAILURE);
        final UserMessageLog failedMessage = userMessageDefaultService.getFailedMessage(messageId);
        Assertions.assertNotNull(failedMessage);
    }

    @Test
    void marksTheUserMessageAsDeleted() {
        final String messageId = "1";
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        SignalMessage signalMessage = Mockito.mock(SignalMessage.class);
        Mockito.when(userMessageLogService.findByMessageIdSafely(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getEntityId()).thenReturn(42L);
        Mockito.when(signalMessageDao.findByUserMessageIdWithUserMessage(messageId, MSHRole.SENDING)).thenReturn(signalMessage);
        Mockito.when(signalMessage.getUserMessage()).thenReturn(userMessage);
        userMessageDefaultService.deleteMessage(messageId, MSHRole.SENDING);
        Mockito.verify(userMessageLog).setDeleted(Mockito.any(Date.class));
        Mockito.verify(userMessageLogService).setMessageAsDeleted(userMessage, userMessageLog);
        Mockito.verify(userMessageLogService).setSignalMessageAsDeleted(signalMessage);
        Mockito.verify(backendNotificationService).notifyMessageDeleted(Mockito.eq(userMessage), Mockito.eq(userMessageLog), Mockito.eq(false), Mockito.any());
        Mockito.verify(partInfoService).clearPayloadData(userMessage.getEntityId());
    }

    @Test
    void marksTheUserMessageAsDeleted_emptySignal() {
        final String messageId = "1";
        long umlEntityId = 42L;
        long umEntityId = 24L;
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageIdSafely(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(signalMessageDao.findByUserMessageIdWithUserMessage(messageId, MSHRole.SENDING)).thenReturn(null);
        Mockito.when(userMessageLog.getEntityId()).thenReturn(umlEntityId);
        Mockito.when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.DOWNLOADED);
        Mockito.when(userMessage.getMessageId()).thenReturn(messageId);
        Mockito.when(userMessage.getEntityId()).thenReturn(umEntityId);
        userMessageDefaultService.deleteMessage(messageId, MSHRole.SENDING);
        Mockito.verify(partInfoService).clearPayloadData(umEntityId);
        Mockito.verify(userMessageLog).setDeleted(Mockito.any(Date.class));
        Mockito.verify(backendNotificationService).notifyMessageDeleted(Mockito.eq(userMessage), Mockito.eq(userMessageLog), Mockito.eq(false), Mockito.any());
        Mockito.verify(userMessageLogService).setMessageAsDeleted(userMessage, userMessageLog);
        Mockito.verify(userMessageLogService).setSignalMessageAsDeleted(null);
    }

    @Test
    void test_sendEnqueued() {
        final String messageId = UUID.randomUUID().toString();
        final Long messageEntityId = 12L;
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        Mockito.when(userMessageLogService.findByEntityId(messageEntityId)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.SEND_ENQUEUED);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES)).thenReturn(2);
        Mockito.when(userMessageLog.getModificationTime()).thenReturn(org.apache.commons.lang3.time.DateUtils.addMinutes(new Date(), -3));
        Mockito.when(userMessageLog.getNextAttempt()).thenReturn(null);
        Mockito.when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        Mockito.doNothing().when(userMessageDefaultService).scheduleSending(userMessage, userMessageLog);
        userMessageDefaultService.sendEnqueuedOrWaitingMessage(messageId, messageEntityId);
        Mockito.verify(reprogrammableService).setRescheduleInfo(Mockito.eq(userMessageLog), Mockito.any(Date.class));
        Mockito.verify(userMessageLogService).update(userMessageLog);
    }

    @Test
    void test_sendEnqueued_nextAttemptBeforeNow() {
        final String messageId = UUID.randomUUID().toString();
        final Long messageEntityId = 12L;
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        Mockito.when(userMessageLogService.findByEntityId(messageEntityId)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.SEND_ENQUEUED);
        Mockito.when(userMessageLog.getEntityId()).thenReturn(messageEntityId);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES)).thenReturn(2);
        Mockito.when(userMessageLog.getModificationTime()).thenReturn(org.apache.commons.lang3.time.DateUtils.addMinutes(new Date(), -3));
        Mockito.when(userMessageLog.getNextAttempt()).thenReturn(Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(10).toInstant()));
        Mockito.when(userMessageDao.findByEntityId(12L)).thenReturn(userMessage);
        Mockito.doNothing().when(userMessageDefaultService).scheduleSending(userMessage, userMessageLog);
        userMessageDefaultService.sendEnqueuedOrWaitingMessage(messageId, messageEntityId);
        Mockito.verify(reprogrammableService).setRescheduleInfo(Mockito.eq(userMessageLog), Mockito.any(Date.class));
        Mockito.verify(userMessageLogService).update(userMessageLog);
    }

    @Test
    void test_sendEnqueued_nextAttemptAfterNowException() {
        final String messageId = UUID.randomUUID().toString();
        final Date receivedDate = org.apache.commons.lang3.time.DateUtils.addMinutes(new Date(), -3);
        final int minutesMandatoryWait = 2;
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.SEND_ENQUEUED);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES)).thenReturn(minutesMandatoryWait);
        Mockito.when(userMessageLog.getModificationTime()).thenReturn(receivedDate);
        Mockito.when(userMessageLog.getNextAttempt()).thenReturn(Date.from(ZonedDateTime.now(ZoneOffset.UTC).plusMinutes(10).toInstant()));
        Mockito.when(userMessageLog.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Assertions.assertThrows(UserMessageException.class, () -> userMessageDefaultService.sendEnqueuedOrWaitingMessage(messageId, null));
    }

    @Test
    void getUserMessagePriority() {
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        String service = "my service";
        String action = "my action";
        Mockito.when(userMessageServiceHelper.getService(userMessage)).thenReturn(service);
        Mockito.when(userMessageServiceHelper.getAction(userMessage)).thenReturn(action);
        userMessageDefaultService.getUserMessagePriority(userMessage);
        Mockito.verify(userMessagePriorityService).getPriority(service, action);
    }


    @Test
    void deleteFailedMessageTest() {
        final String messageId = UUID.randomUUID().toString();
        Mockito.doReturn(Mockito.mock(UserMessageLog.class)).when(userMessageDefaultService).getFailedMessage(messageId);
        Mockito.doNothing().when(userMessageDefaultService).deleteMessage(messageId, MSHRole.SENDING);
        userMessageDefaultService.deleteFailedMessage(messageId);
        Mockito.verify(userMessageDefaultService).getFailedMessage(messageId);
        Mockito.verify(userMessageDefaultService).deleteMessage(messageId, MSHRole.SENDING);
    }

    @Test
    void scheduleSendingPullReceiptWithRetryCountTest() {
        final String messageId = UUID.randomUUID().toString();
        final String pModeKey = "pModeKey";
        final int retryCount = 3;
        userMessageDefaultService.scheduleSendingPullReceipt(messageId, 1L, pModeKey, retryCount);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(sendPullReceiptQueue));
    }

    @Test
    void scheduleSplitAndJoinReceiveFailedTest() {
        final String sourceMessageId = UUID.randomUUID().toString();
        final String groupId = "groupId";
        final String errorCode = "ebms3ErrorCode";
        final String errorDetail = "ebms3ErrorDetail";
        userMessageDefaultService.scheduleSplitAndJoinReceiveFailed(groupId, sourceMessageId, errorCode, errorDetail);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSendingSignalErrorTest() {
        final String messageId = UUID.randomUUID().toString();
        final String pmodeKey = "pmodeKey";
        final String ebMS3ErrorCode = "ebms3ErrorCode";
        final String errorDetail = "ebms3ErrorDetail";
        userMessageDefaultService.scheduleSendingSignalError(messageId, ebMS3ErrorCode, errorDetail, pmodeKey);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSourceMessageReceiptTest() {
        final String messageId = UUID.randomUUID().toString();
        final String pmodeKey = "pmodeKey";
        userMessageDefaultService.scheduleSourceMessageReceipt(messageId, pmodeKey);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSourceMessageRejoinTest() {
        final String groupId = "groupId";
        final String file = "SourceMessageFile";
        final String backendName = "backendName";
        userMessageDefaultService.scheduleSourceMessageRejoin(groupId, file, backendName);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSourceMessageRejoinFileTest() {
        final String groupId = "groupId";
        final String backendName = "backendName";
        userMessageDefaultService.scheduleSourceMessageRejoinFile(groupId, backendName);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSetUserMessageFragmentAsFailedTest() {
        final String messageId = UUID.randomUUID().toString();
        userMessageDefaultService.scheduleSetUserMessageFragmentAsFailed(messageId, MSHRole.SENDING);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSplitAndJoinSendFailedTest() {
        final String groupId = "groupId";
        final String errorDetail = "ebms3ErrorDetail";
        userMessageDefaultService.scheduleSplitAndJoinSendFailed(groupId, errorDetail);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(splitAndJoinQueue));
    }

    @Test
    void scheduleSourceMessageSendingTest() {
        final String messageId = UUID.randomUUID().toString();
        Long messageEntityId = 1L;
        DispatchMessageCreator dispatchMessageCreator = Mockito.mock(DispatchMessageCreator.class);
        JmsMessage jmsMessage = Mockito.mock(JmsMessage.class);
        Mockito.when(userMessageDefaultService.getDispatchMessageCreator(messageId, messageEntityId)).thenReturn(dispatchMessageCreator);
        Mockito.when(dispatchMessageCreator.createMessage()).thenReturn(jmsMessage);
        userMessageDefaultService.scheduleSourceMessageSending(messageId, messageEntityId);
        Mockito.verify(jmsManager).sendMessageToQueue(Mockito.any(JmsMessage.class), Mockito.eq(sendLargeMessageQueue));
    }


    @Test
    void testPayloadExtension() {
        final String originalExtension = ".xml";
        final String originalMimeType = "text/xml";
        PartInfo partInfoNotCompressed = Mockito.mock(PartInfo.class);
        PartInfo partInfoCompressed = Mockito.mock(PartInfo.class);
        PartProperty mimeTypeProperty = new PartProperty();
        mimeTypeProperty.setName(MIME_TYPE);
        mimeTypeProperty.setValue(originalMimeType);
        PartProperty compressionProperty = new PartProperty();
        compressionProperty.setName(MessageConstants.COMPRESSION_PROPERTY_KEY);
        compressionProperty.setValue(MessageConstants.COMPRESSION_PROPERTY_VALUE);
        Mockito.when(partInfoNotCompressed.getPartProperties()).thenReturn(Collections.singleton(mimeTypeProperty));
        Mockito.when(fileServiceUtil.getExtension(originalMimeType)).thenReturn(originalExtension);
        Mockito.when(partInfoCompressed.getPartProperties()).thenReturn(new HashSet<>(Arrays.asList(mimeTypeProperty, compressionProperty)));
        Assertions.assertEquals(originalExtension, userMessageDefaultService.getPayloadExtension(partInfoNotCompressed));
        Assertions.assertEquals(originalExtension, userMessageDefaultService.getPayloadExtension(partInfoCompressed));
    }

    @Test
    void testPayloadName() {
        PartInfo partInfoWithBodyload = Mockito.mock(PartInfo.class);
        PartInfo partInfoWithPayload = Mockito.mock(PartInfo.class);
        PartInfo partInfoWithPartProperties = Mockito.mock(PartInfo.class);
        PartProperty partProperty = Mockito.mock(PartProperty.class);
        Set<PartProperty> partProperties = new HashSet<>();
        partProperties.add(partProperty);
        Mockito.when(partInfoWithBodyload.getHref()).thenReturn(null);
        Mockito.when(partInfoWithPayload.getHref()).thenReturn("cid:1234");
        Mockito.when(partInfoWithPartProperties.getHref()).thenReturn("cid:1234");
        Mockito.when(partInfoWithPartProperties.getPartProperties()).thenReturn(partProperties);
        Mockito.when(partProperty.getName()).thenReturn(PAYLOAD_NAME);
        Mockito.when(partProperty.getValue()).thenReturn("test.txt");
        Mockito.when(userMessageDefaultService.getPayloadExtension(partInfoWithPayload)).thenReturn(".xml");
        Assertions.assertEquals("bodyload.xml", userMessageDefaultService.getPayloadName(partInfoWithBodyload));
        Assertions.assertEquals("1234Payload.xml", userMessageDefaultService.getPayloadName(partInfoWithPayload));
        Assertions.assertEquals("test.txt", userMessageDefaultService.getPayloadName(partInfoWithPartProperties));
    }

    @Test
    void getUserMessageById() {
        final String messageId = UUID.randomUUID().toString();
        UserMessage userMessage = new UserMessage();
        Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);
        UserMessage result = userMessageDefaultService.getUserMessageById(messageId, MSHRole.RECEIVING);
        Assertions.assertEquals(userMessage, result);
    }

    @Test
    void getUserMessageById_notFound() {
        final String messageId = UUID.randomUUID().toString();
        Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(null);
        Assertions.assertThrows(MessageNotFoundException.class,
                () ->  userMessageDefaultService.getUserMessageById(messageId, MSHRole.RECEIVING));
        Mockito.verify(auditService, Mockito.never()).addMessageDownloadedAudit(messageId, MSHRole.RECEIVING);
    }

    @Test
    void getMessageInFinalStatus() {
        final String messageId = "1";
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(null);
        MessageNotFoundException ex = assertThrows(MessageNotFoundException.class,
                () -> userMessageDefaultService.getMessageNotInFinalStatus(messageId, MSHRole.SENDING));
        Assertions.assertTrue(ex.getMessage().contains("Message [1] does not exist"));
    }

    @Test
    void getMessageNotInFinalStatus() {
        final String messageId = "1";
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.SEND_ENQUEUED);
        final UserMessageLog message = userMessageDefaultService.getMessageNotInFinalStatus(messageId, MSHRole.SENDING);
        Assertions.assertNotNull(message);
    }

    @Test
    void getMessageNotInFinalStatus_FinalState() {
        final String messageId = "1";
        UserMessageLog userMessageLog = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);
        Mockito.when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.ACKNOWLEDGED);
        try {
            userMessageDefaultService.getMessageNotInFinalStatus(messageId, MSHRole.SENDING);
            fail();
        } catch (UserMessageException ex) {
            Assertions.assertTrue(ex.getMessage().contains("Message [1] is in final state [" + MessageStatus.ACKNOWLEDGED.name() + "]"));
        }
    }

    @Test
    void deleteMessageNotInFinalStatus() {
        final String messageId = UUID.randomUUID().toString();
        UserMessageLog mes = Mockito.mock(UserMessageLog.class);
        Mockito.doReturn(mes).when(userMessageDefaultService).getMessageNotInFinalStatus(messageId, MSHRole.SENDING);
        MSHRoleEntity sendingRole = new MSHRoleEntity();
        sendingRole.setRole(MSHRole.SENDING);
        Mockito.when(mes.getMshRole()).thenReturn(sendingRole);
        Mockito.doNothing().when(userMessageDefaultService).deleteMessage(messageId, MSHRole.SENDING);

        userMessageDefaultService.deleteMessageNotInFinalStatus(messageId, MSHRole.SENDING);

        Mockito.verify(userMessageDefaultService).getMessageNotInFinalStatus(messageId, MSHRole.SENDING);
        Mockito.verify(userMessageDefaultService).deleteMessage(messageId, MSHRole.SENDING);
    }

    @Test
    void deleteMessagesDuringPeriod() {
        final String messageId = "1";
        UserMessageLogDto userMessageLogDto = Mockito.mock(UserMessageLogDto.class);
        List<UserMessageLogDto> messagesToDelete = new ArrayList<>();
        messagesToDelete.add(userMessageLogDto);
        final String originalUserFromSecurityContext = "C4";
        Mockito.when(userMessageLogDto.getMessageId()).thenReturn(messageId);
        Mockito.when(userMessageLogDto.getMshRole()).thenReturn(MSHRole.SENDING);
        Mockito.when(userMessageLogService.findMessagesToDeleteNotInFinalStatus(originalUserFromSecurityContext, 1L, 2L)).thenReturn(messagesToDelete);
        userMessageDefaultService.deleteMessagesNotInFinalStatusDuringPeriod(1L, 2L, originalUserFromSecurityContext);
        Mockito.verify(userMessageLogService).findMessagesToDeleteNotInFinalStatus(originalUserFromSecurityContext, 1L, 2L);
        Mockito.verify(userMessageDefaultService).deleteMessage(messageId, MSHRole.SENDING);
    }

    @Test
    void test_checkCanDownloadWithMaxDownLoadSize() {
        String messageId = "messageId";
        UserMessageLog existingMessage = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(Mockito.anyString(), Mockito.any())).thenReturn(existingMessage);
        Mockito.when(existingMessage.getDeleted()).thenReturn(null);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE)).thenReturn(1);
        Mockito.when(partInfoService.findPartInfoTotalLength(existingMessage.getEntityId())).thenReturn(1000L);
        MessagingException ex = assertThrows(MessagingException.class,
                () -> userMessageDefaultService.checkCanGetMessageContent(messageId, MSHRole.RECEIVING));
        Assertions.assertEquals("[DOM_001]:The message size exceeds maximum download size limit: 1", ex.getMessage());
    }

    @Test
    void test_checkCanDownloadWithDeletedMessage() {
        UserMessageLog deletedMessage = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(Mockito.anyString(), Mockito.any())).thenReturn(deletedMessage);
        Mockito.when(deletedMessage.getDeleted()).thenReturn(new Date());
        MessagingException ex = assertThrows(MessagingException.class,
                () -> userMessageDefaultService.checkCanGetMessageContent("messageId", MSHRole.RECEIVING));
        Assertions.assertTrue(ex.getMessage().contains("[DOM_001]:Message content is no longer available for message id:"));
    }

    @Test
    void test_checkCanDownloadWithExistingMessage() {
        UserMessageLog existingMessage = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(Mockito.anyString(), Mockito.any())).thenReturn(existingMessage);
        Mockito.when(existingMessage.getDeleted()).thenReturn(null);
        Mockito.when(partInfoService.findPartInfoTotalLength(existingMessage.getEntityId())).thenReturn(1L);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE)).thenReturn(10);
        Mockito.when(partInfoService.areAllPayloadsUploaded(existingMessage.getEntityId())).thenReturn(true);
        userMessageDefaultService.checkCanGetMessageContent("messageId", MSHRole.RECEIVING);
    }

    @Test
    void test_checkCanDownloadWithUnavailableAttachments() {
        String messageId = "messageId";
        UserMessageLog existingMessage = Mockito.mock(UserMessageLog.class);
        Mockito.when(userMessageLogService.findByMessageId(Mockito.anyString(), Mockito.any())).thenReturn(existingMessage);
        Mockito.when(existingMessage.getDeleted()).thenReturn(null);
        Mockito.when(partInfoService.findPartInfoTotalLength(existingMessage.getEntityId())).thenReturn(1L);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE)).thenReturn(10);
        Mockito.when(partInfoService.areAllPayloadsUploaded(existingMessage.getEntityId())).thenReturn(false);
        MessagingException ex = assertThrows(MessagingException.class,
                () -> userMessageDefaultService.checkCanGetMessageContent(messageId, MSHRole.RECEIVING));
        Assertions.assertEquals("[DOM_001]:Message attachments are not available for download for message id: " + messageId, ex.getMessage());
    }

    @Test
    void test_getMessageEnvelopesAsZipWhenUnavailable() {
        String messageId = "messageId";
        Mockito.when(nonRepudiationService.getMessageEnvelopes(messageId, MSHRole.RECEIVING)).thenReturn(Collections.emptyMap());
        MessagingException ex = assertThrows(MessagingException.class,
                () -> userMessageDefaultService.getMessageEnvelopesAsZip(messageId, MSHRole.RECEIVING));
        Assertions.assertEquals("[DOM_001]:Message envelopes are not available for download for message id: " + messageId, ex.getMessage());
    }

    @Test
    void test_checkCanDownloadWhenNoMessage() {
        Mockito.when(userMessageLogService.findByMessageId(Mockito.anyString(), Mockito.any())).thenReturn(null);
        MessagingException ex = assertThrows(MessagingException.class,
                () -> userMessageDefaultService.checkCanGetMessageContent("messageId", MSHRole.RECEIVING));
        Assertions.assertEquals("[DOM_001]:No message found for message id: messageId", ex.getMessage());
    }

    @Test
    public void setMDCContext_override() {
        UserMessage userMessage1 = getUserMessage(UUID.randomUUID().toString());
        UserMessage userMessage2 = getUserMessage(UUID.randomUUID().toString());

        UserMessageDefaultService.setMDCContext(userMessage1);
        assertEquals(userMessage1.getMessageId(), LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID));

        UserMessageDefaultService.setMDCContext(userMessage2);
        assertEquals(userMessage2.getMessageId(), LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID));

        LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ID);
        LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID);
        LOG.removeMDC(DomibusLogger.MDC_FROM);
        LOG.removeMDC(DomibusLogger.MDC_TO);
        LOG.removeMDC(DomibusLogger.MDC_SERVICE);
        LOG.removeMDC(DomibusLogger.MDC_CONVERSATION_ID);
        LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ROLE);
        LOG.removeMDC(DomibusLogger.MDC_ACTION);
    }

    private UserMessage getUserMessage(String string) {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(string);
        userMessage.setEntityId(new Random().nextLong());
        userMessage.setPartyInfo(getPartyInfo());
        ServiceEntity service = new ServiceEntity();
        service.setType("serviceType");
        service.setValue("serviceValue");
        userMessage.setService(service);
        userMessage.setConversationId(UUID.randomUUID().toString());
        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.SENDING);
        userMessage.setMshRole(mshRole);
        return userMessage;
    }

    private PartyInfo getPartyInfo() {
        PartyInfo partyInfo = new PartyInfo();
        From from = new From();
        from.setFromPartyId(getPartyId("FromPartyType", "FromPartyValue"));
        from.setFromRole(getRole("role"));
        partyInfo.setFrom(from);
        To to = new To();
        to.setToPartyId(getPartyId("ToPartyType", "ToPartyValue"));
        to.setToRole(getRole("role"));
        partyInfo.setTo(to);
        return partyInfo;
    }

    private PartyRole getRole(String role) {
        PartyRole partyRole = new PartyRole();
        partyRole.setValue(role);
        return partyRole;
    }

    private PartyId getPartyId(String type, String value) {
        PartyId partyId = new PartyId();
        partyId.setType(type);
        partyId.setValue(value);
        return partyId;
    }

    @Test
    void getMessageContentWithAttachments_returnsClearPayloadStream_whenPayloadIsAvailable() throws MessageNotFoundException {
        // given
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        PartInfo partInfo = partInfoWithDataHandler();
        InputStream clearInputStream = new ByteArrayInputStream("<payload/>".getBytes(StandardCharsets.UTF_8));
        givenMessageWithPayload(userMessage, partInfo);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenReturn(clearInputStream);

        // when
        Map<String, InputStream> result = userMessageDefaultService.getMessageContentWithAttachments(MESSAGE_ID, MSHRole.SENDING);

        // then
        Assertions.assertEquals(2, result.size());
        Assertions.assertTrue(result.containsKey("message.xml"));
        Assertions.assertSame(clearInputStream, result.get("messagePayload"));
        Mockito.verify(auditService).addMessageDownloadedAudit(MESSAGE_ID, MSHRole.SENDING);
    }

    @Test
    void getMessageContentWithAttachments_throwsMessagingException_whenClearPayloadCannotBeRead() {
        // given
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        PartInfo partInfo = partInfoWithDataHandler();
        DomibusPayloadException readFailure = new DomibusPayloadException("read failure");
        givenMessageWithPayload(userMessage, partInfo);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenThrow(readFailure);

        // when
        MessagingException exception = Assertions.assertThrows(MessagingException.class,
                () -> userMessageDefaultService.getMessageContentWithAttachments(MESSAGE_ID, MSHRole.SENDING));

        // then
        Assertions.assertSame(readFailure, exception.getCause());
        Mockito.verify(auditService, Mockito.never()).addMessageDownloadedAudit(MESSAGE_ID, MSHRole.SENDING);
    }

    private PartInfo partInfoWithDataHandler() {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(Mockito.mock(DataHandler.class));
        return partInfo;
    }

    private void givenMessageWithPayload(UserMessage userMessage, PartInfo partInfo) {
        List<PartInfo> partInfos = Collections.singletonList(partInfo);
        Mockito.when(userMessageDao.findByMessageId(MESSAGE_ID, MSHRole.SENDING)).thenReturn(userMessage);
        Mockito.when(partInfoService.findPartInfo(userMessage)).thenReturn(partInfos);
        Mockito.when(messageConverterService.getAsByteArray(userMessage, partInfos)).thenReturn(new byte[0]);
        Mockito.when(domibusStringUtil.sanitizeFileName(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    }
}
