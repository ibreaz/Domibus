package eu.domibus.core.message.pull;

import eu.domibus.api.model.*;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.api.model.ProcessingType.PULL;
import static eu.domibus.api.model.ProcessingType.PUSH;

/**
 * @author Soumya Chandran
 * @since 4.2
 */

@ExtendWith(MockitoExtension.class)
public class PullMessageStateServiceImplTest {

    @Spy
    @InjectMocks
    PullMessageStateServiceImpl pullMessageStateService;

    @Mock
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    protected UserMessageLogDefaultService userMessageLogDefaultService;

    @Mock
    protected UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    protected UserMessageDao userMessageDao;

    @Mock
    protected ErrorLogService errorLogService;

    @Test
    public void expirePullMessageTest() {
        final String messageId = "messageId";
        UserMessageLog userMessageLog = org.mockito.Mockito.mock(UserMessageLog.class);
        UserMessage userMessage = org.mockito.Mockito.mock(UserMessage.class);
        Long entityId = 123L;
        org.mockito.Mockito.when(userMessageLog.getEntityId()).thenReturn(entityId);
        org.mockito.Mockito.when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        org.mockito.Mockito.when(userMessageLogDefaultService.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageLog);

        org.mockito.Mockito.doNothing().when(rawEnvelopeLogDao).deleteUserMessageRawEnvelope(entityId);
        org.mockito.Mockito.doNothing().when(pullMessageStateService).sendFailed(userMessageLog, userMessage);

        pullMessageStateService.expirePullMessage(messageId);

        org.mockito.Mockito.verify(userMessageLogDefaultService).findByMessageId(messageId, MSHRole.SENDING);
        org.mockito.Mockito.verify(rawEnvelopeLogDao).deleteUserMessageRawEnvelope(entityId);
        org.mockito.Mockito.verify(pullMessageStateService).sendFailed(userMessageLog, userMessage);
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

        pullMessageStateService.sendFailed(userMessageLog, userMessage);

        org.mockito.Mockito.verify(updateRetryLoggingService).messageFailed(userMessage, userMessageLog);
    }

    @Test
    public void sendFailedWithNullUserMessageLogTest() {
        pullMessageStateService.sendFailed(null, null);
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
