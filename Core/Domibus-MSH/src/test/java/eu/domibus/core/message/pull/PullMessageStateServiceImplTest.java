package eu.domibus.core.message.pull;

import eu.domibus.api.model.*;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static eu.domibus.api.model.ProcessingType.PULL;
import static eu.domibus.api.model.ProcessingType.PUSH;

/**
 * @author Soumya Chandran
 * @since 4.2
 */

@ExtendWith(MockitoExtension.class)
public class PullMessageStateServiceImplTest {

    @InjectMocks
    PullMessageStateServiceImpl pullMessageStateService;

    @Mock
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    protected UserMessageLogDefaultService userMessageLogDefaultService;

    @Mock
    protected UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    protected BackendNotificationService backendNotificationService;

    @Mock
    protected UserMessageDao userMessageDao;

    @Mock
    protected MessageStatusDao messageStatusDao;

    @Mock
    protected ErrorLogService errorLogService;

    @Test
    @Disabled("EDELIVERY-16821")
    public void expirePullMessageTest() {
        final String messageId = "messageId";
        UserMessageLog userMessageLog = org.mockito.Mockito.mock(UserMessageLog.class);
        Long entityId = 123L;
        org.mockito.Mockito.when(userMessageLog.getEntityId()).thenReturn(entityId);
        org.mockito.Mockito.when(userMessageLogDefaultService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);

        org.mockito.Mockito.doNothing().when(rawEnvelopeLogDao).deleteUserMessageRawEnvelope(entityId);
        org.mockito.Mockito.doNothing().when(pullMessageStateService).sendFailed(userMessageLog, messageId);

        pullMessageStateService.expirePullMessage(messageId);

        org.mockito.Mockito.verify(userMessageLogDefaultService).findByMessageId(messageId, MSHRole.SENDING);
        org.mockito.Mockito.verify(rawEnvelopeLogDao).deleteUserMessageRawEnvelope(entityId);
        org.mockito.Mockito.verify(pullMessageStateService).sendFailed(userMessageLog, messageId);
    }

    @Test
    public void sendFailedTest() {
        final String messageId = "messageId";
        UserMessageLog userMessageLog = org.mockito.Mockito.mock(UserMessageLog.class);
        UserMessage userMessage = new UserMessage();
        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.SENDING);
        userMessage.setMshRole(mshRole);
        userMessage.setPartyInfo(new PartyInfo());
        org.mockito.Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessage);

        pullMessageStateService.sendFailed(userMessageLog, messageId);

        org.mockito.Mockito.verify(updateRetryLoggingService).messageFailed(userMessage, userMessageLog, PULL);
    }

    @Test
    public void sendFailedWithNullUserMessageTest() {
        final String messageId = "messageId";
        UserMessageLog userMessageLog = org.mockito.Mockito.mock(UserMessageLog.class);
        org.mockito.Mockito.when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(null);

        pullMessageStateService.sendFailed(userMessageLog, messageId);

        org.mockito.Mockito.verify(updateRetryLoggingService, org.mockito.Mockito.never()).messageFailed(org.mockito.Mockito.any(), org.mockito.Mockito.eq(userMessageLog), org.mockito.Mockito.eq(PUSH));
    }

    @Test
    public void sendFailedWithNullUserMessageLogTest() {
        final String messageId = "messageId";
        pullMessageStateService.sendFailed(null, messageId);
        org.mockito.Mockito.verifyNoInteractions(updateRetryLoggingService);
    }

    @Test
    public void resetTest() {
        UserMessageLog userMessageLog = org.mockito.Mockito.mock(UserMessageLog.class);
        UserMessage userMessage = org.mockito.Mockito.mock(UserMessage.class);

        pullMessageStateService.reset(userMessageLog, userMessage);

        org.mockito.Mockito.verify(userMessageLogDefaultService).updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.READY_TO_PULL);
        org.mockito.Mockito.verify(userMessageLogDefaultService, org.mockito.Mockito.never()).update(userMessageLog);
    }

}
