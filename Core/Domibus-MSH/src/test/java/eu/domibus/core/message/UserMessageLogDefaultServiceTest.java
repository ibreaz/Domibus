package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.dictionary.NotificationStatusDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.sql.Timestamp;
import java.util.Date;

import static eu.domibus.api.model.MSHRole.SENDING;
import static eu.domibus.api.model.MessageStatus.DELETED;
import static eu.domibus.api.model.MessageStatus.SEND_ENQUEUED;
import static eu.domibus.api.model.NotificationStatus.NOTIFIED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "ConstantConditions"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class UserMessageLogDefaultServiceTest {

    @InjectMocks
    UserMessageLogDefaultService userMessageLogDefaultService;

    @Mock
    UserMessageLogDao userMessageLogDao;

    @Mock
    SignalMessageLogDao signalMessageLogDao;

    @Mock
    BackendNotificationService backendNotificationService;

    @Mock
    protected MessageStatusDao messageStatusDao;

    @Mock
    protected MshRoleDao mshRoleDao;

    @Mock
    protected NotificationStatusDao notificationStatusDao;

    @Mock
    EventService eventService;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Test
     void setSignalMessageAsDeleted_signalIsNull() {
        assertFalse(userMessageLogDefaultService.setSignalMessageAsDeleted((SignalMessage) null));
    }

    @Test
    void setSignalMessageAsDeleted_messageIdIsNull(@Mock final SignalMessage signalMessage) {
        when(signalMessage.getSignalMessageId()).thenReturn(null);
        assertFalse(userMessageLogDefaultService.setSignalMessageAsDeleted(signalMessage));
    }

    @Test
    void setSignalMessageAsDeleted_messageIdIsBlank(@Mock final SignalMessage signalMessage) {
        when(signalMessage.getSignalMessageId()).thenReturn("");
        assertFalse(userMessageLogDefaultService.setSignalMessageAsDeleted(signalMessage));
    }

    @Test
    void setSignalMessageAsDeleted_ok(@Mock final SignalMessage signalMessage,
            @Mock final SignalMessageLog signalMessageLog) {
        String messageId = "1";
        final MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(DELETED);
        when(signalMessage.getSignalMessageId()).thenReturn(messageId);
        when(signalMessageLogDao.read(signalMessage.getEntityId())).thenReturn(signalMessageLog);
        when(messageStatusDao.findByValue(MessageStatus.DELETED)).thenReturn(messageStatusEntity);

        assertTrue(userMessageLogDefaultService.setSignalMessageAsDeleted(signalMessage));
        verify(signalMessageLog).setDeleted(any(Date.class));

        verify(signalMessageLog).setMessageStatus(messageStatusEntity);
    }

    @Test
    void testSave() {
        final String messageId = "1";
        final String messageStatus = SEND_ENQUEUED.toString();
        final String notificationStatus = NOTIFIED.toString();
        final String mshRole = SENDING.toString();
        final Integer maxAttempts = 10;
        final String backendName = "JMS";

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setConversationId(messageId);

        MSHRoleEntity mshRoleEntity = new MSHRoleEntity();
        mshRoleEntity.setRole(SENDING);

        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(SEND_ENQUEUED);

        NotificationStatusEntity notificationStatusEntity = new NotificationStatusEntity();
        notificationStatusEntity.setStatus(NOTIFIED);
        when(messageStatusDao.findByValue(SEND_ENQUEUED)).thenReturn(messageStatusEntity);
        when(mshRoleDao.findByValue(SENDING)).thenReturn(mshRoleEntity);
        when(notificationStatusDao.findByValue(NOTIFIED)).thenReturn(notificationStatusEntity);

        userMessageLogDefaultService.save(new LegConfiguration(), userMessage, messageStatus, notificationStatus, mshRole, ProcessingType.PUSH, maxAttempts, backendName, DynamicDiscoveryValueSource.FINAL_RECIPIENT);

        ArgumentCaptor<UserMessageLog> userMessageLogCaptor = ArgumentCaptor.forClass(UserMessageLog.class);
        verify(userMessageLogDao).create(userMessageLogCaptor.capture());
        UserMessageLog userMessageLog = userMessageLogCaptor.getValue();
        Assertions.assertEquals(messageId, userMessageLog.getUserMessage().getMessageId());
        Assertions.assertEquals(SEND_ENQUEUED, userMessageLog.getMessageStatus());
        Assertions.assertEquals(NOTIFIED, userMessageLog.getNotificationStatus().getStatus());
        Assertions.assertEquals(SENDING, userMessageLog.getMshRole().getRole());
        Assertions.assertEquals(maxAttempts.intValue(), userMessageLog.getSendAttemptsMax());
        Assertions.assertEquals(backendName, userMessageLog.getBackend());
        Assertions.assertEquals(DynamicDiscoveryValueSource.FINAL_RECIPIENT, userMessageLog.getDynamicDiscoveryValueSource());
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), any(), eq(SEND_ENQUEUED), any(Timestamp.class), nullable(Boolean.class));
    }

    @Test
    void testUpdateMessageStatus(@Mock final UserMessageLog messageLog,
            @Mock final UserMessage userMessage) {
        final MessageStatus messageStatus = SEND_ENQUEUED;

        userMessageLogDefaultService.updateUserMessageStatus(userMessage, messageLog, messageStatus);
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(messageLog), eq(messageStatus), any(Timestamp.class), nullable(Boolean.class));
        verify(userMessageLogDao).setMessageStatus(messageLog, messageStatus);
    }

    @Test
    void testSetMessageAsDeleted(@Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog) {

        when(userMessage.isTestMessage()).thenReturn(true);
        MSHRoleEntity deletedMshRole = new MSHRoleEntity();
        deletedMshRole.setRole(SENDING);
        when(userMessageLog.getMshRole()).thenReturn(deletedMshRole);
        // a test message goes down the monitoring-event branch, which reads the party info
        when(userMessage.getPartyInfo()).thenReturn(new PartyInfo());

        userMessageLogDefaultService.setMessageAsDeleted(userMessage, userMessageLog);
        verify(userMessageLogDao).setMessageStatus(userMessageLog, MessageStatus.DELETED);
    }

    @Test
    void testSetMessageAsDownloaded(@Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog) {

        userMessageLogDefaultService.setMessageAsDownloaded(userMessage, userMessageLog);
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.DOWNLOADED), any(Timestamp.class), nullable(Boolean.class));

        verify(userMessageLogDao).setMessageStatus(userMessageLog, MessageStatus.DOWNLOADED);
    }

    @Test
    void testSetMessageAsAcknowledged(@Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog) {

        userMessageLogDefaultService.setMessageAsAcknowledged(userMessage, userMessageLog);
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.ACKNOWLEDGED), any(Timestamp.class), nullable(Boolean.class));

        verify(userMessageLogDao).setMessageStatus(userMessageLog, MessageStatus.ACKNOWLEDGED);
    }

    @Test
    void testSetMessageAsAckWithWarnings(@Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog) {

        userMessageLogDefaultService.setMessageAsAckWithWarnings(userMessage, userMessageLog);
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.ACKNOWLEDGED_WITH_WARNING), any(Timestamp.class), nullable(Boolean.class));

        verify(userMessageLogDao).setMessageStatus(userMessageLog, MessageStatus.ACKNOWLEDGED_WITH_WARNING);
    }

    @Test
    void tesSetMessageAsSendFailure(@Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog) {

        userMessageLogDefaultService.setMessageAsSendFailure(userMessage, userMessageLog);
        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.SEND_FAILURE), any(Timestamp.class), nullable(Boolean.class));

        verify(userMessageLogDao).setMessageStatus(userMessageLog, MessageStatus.SEND_FAILURE);
    }

    @Test
    void updateUserMessageStatus_storedOverrideSet_overridesTheLegConfiguration(@Mock UserMessage userMessage,
                                                                                @Mock UserMessageLog userMessageLog) {

        when(userMessageLog.getAsyncNotificationOverride()).thenReturn(Boolean.TRUE);

        userMessageLogDefaultService.updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.ACKNOWLEDGED, Boolean.FALSE);

        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.ACKNOWLEDGED), any(Timestamp.class), eq(Boolean.TRUE));
    }

    @Test
    void updateUserMessageStatus_noStoredOverride_usesTheLegConfiguration(@Mock UserMessage userMessage,
                                                                          @Mock UserMessageLog userMessageLog) {

        when(userMessageLog.getAsyncNotificationOverride()).thenReturn(null);

        userMessageLogDefaultService.updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.ACKNOWLEDGED, Boolean.TRUE);

        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.ACKNOWLEDGED), any(Timestamp.class), eq(Boolean.TRUE));
    }

    @Test
    void updateUserMessageStatus_nothingDefined_isForwardedAsNull(@Mock UserMessage userMessage,
                                                                  @Mock UserMessageLog userMessageLog) {

        // neither the message log nor the leg defines it: the flag must reach BackendNotificationService untouched,
        // so that the default is applied there and nowhere else
        when(userMessageLog.getAsyncNotificationOverride()).thenReturn(null);

        userMessageLogDefaultService.updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.ACKNOWLEDGED);

        verify(backendNotificationService).notifyOfMessageStatusChange(eq(userMessage), eq(userMessageLog), eq(MessageStatus.ACKNOWLEDGED), any(Timestamp.class), isNull());
    }

    @Test
    void testSave2() {
        final String messageId = "1";
        final String messageStatus = MessageStatus.SEND_ENQUEUED.toString();
        final String notificationStatus = NotificationStatus.NOTIFIED.toString();
        final String mshRole = MSHRole.SENDING.toString();
        final Integer maxAttempts = 10;
        final String mpc = " default";
        final String backendName = "JMS";
        final String endpoint = "http://localhost";

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setTestMessage(true);
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(MessageStatus.SEND_ENQUEUED);
        MSHRoleEntity mshRoleEntity = new MSHRoleEntity();
        NotificationStatusEntity notifStatus = new NotificationStatusEntity();
        when(messageStatusDao.findByValue(MessageStatus.valueOf(messageStatus))).thenReturn(messageStatusEntity);
        when(mshRoleDao.findByValue(MSHRole.valueOf(mshRole))).thenReturn(mshRoleEntity);
        when(notificationStatusDao.findByValue(NotificationStatus.valueOf(notificationStatus))).thenReturn(notifStatus);

        userMessageLogDefaultService.save(new LegConfiguration(), userMessage, messageStatus, notificationStatus, mshRole, ProcessingType.PUSH, maxAttempts, backendName, DynamicDiscoveryValueSource.FINAL_RECIPIENT);

        assertEquals(messageId, userMessage.getMessageId());
        ArgumentCaptor<UserMessageLog> userMessageLogCaptor = ArgumentCaptor.forClass(UserMessageLog.class);
        verify(userMessageLogDao).create(userMessageLogCaptor.capture());
        UserMessageLog userMessageLog = userMessageLogCaptor.getValue();
        assertEquals(MessageStatus.SEND_ENQUEUED, userMessageLog.getMessageStatus());
        assertEquals(notifStatus, userMessageLog.getNotificationStatus());
        assertEquals(mshRoleEntity, userMessageLog.getMshRole());
        assertEquals(maxAttempts.intValue(), userMessageLog.getSendAttemptsMax());
        assertEquals(backendName, userMessageLog.getBackend());
        assertEquals(DynamicDiscoveryValueSource.FINAL_RECIPIENT, userMessageLog.getDynamicDiscoveryValueSource());
    }

}
