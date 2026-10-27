package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.pull.PullRequestSenderService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.usermessage.UserMessageRestoreService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.ext.delegate.mapper.MessageExtMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageMonitoringServiceDelegateTest {

    public static final String ORIGINAL_USER = "originalUser";
    @InjectMocks
    MessageMonitoringServiceDelegate messageMonitoringServiceDelegate;

    @Mock
    UserMessageService userMessageService;

    @Mock
    MessageExtMapper messageExtMapper;

    @Mock
    PullRequestSenderService pullRequestSenderService;

    @Mock
    MessageAttemptService messageAttemptService;

    @Mock
    UserMessageSecurityService userMessageSecurityService;

    @Mock
    AuthUtils authUtils;

    @Mock
    UserMessageRestoreService restoreService;

    @Test
    public void testGetFailedMessages() {
        final String originalUserFromSecurityContext = "C4";
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(originalUserFromSecurityContext);

        messageMonitoringServiceDelegate.getFailedMessages();
        verify(userMessageService).getFailedMessages(null, originalUserFromSecurityContext);
    }

    @Test
    public void testGetFailedMessagesForFinalRecipient() {
        final String finalRecipient = "C4";
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);

        messageMonitoringServiceDelegate.getFailedMessages(finalRecipient);
        verify(userMessageService).getFailedMessages(finalRecipient, ORIGINAL_USER);
    }

    @Test
    public void testGetFailedMessageInterval() {
        final String messageId = "1";

        messageMonitoringServiceDelegate.getFailedMessageInterval(messageId);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId, MSHRole.SENDING);
        verify(userMessageService).getFailedMessageElapsedTime(messageId);
    }

    @Test
    public void testDeleteFailedMessage() {
        final String messageId = "1";

        messageMonitoringServiceDelegate.deleteFailedMessage(messageId);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId, MSHRole.SENDING);
        verify(userMessageService).deleteFailedMessage(messageId);
    }

    @Test
    public void testGetAttemptsHistory() {
        final String messageId = "1";
        ArrayList<MessageAttempt> attemptsHistory = new ArrayList<>();
        when(messageAttemptService.getAttemptsHistory(messageId)).thenReturn(attemptsHistory);

        messageMonitoringServiceDelegate.getAttemptsHistory(messageId);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId, MSHRole.SENDING);
        verify(messageExtMapper).messageAttemptToMessageAttemptDTO(attemptsHistory);
    }

    @Test
    public void deleteMessagesDuringPeriod() {

        final String originalUserFromSecurityContext = "C4";

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(originalUserFromSecurityContext);

        messageMonitoringServiceDelegate.deleteMessagesDuringPeriod(1L, 2L);
        verify(userMessageService).deleteMessagesNotInFinalStatusDuringPeriod(1L, 2L, originalUserFromSecurityContext);
    }

    @Test
    public void deleteMessageNotInFinalStatus() {
        final String messageId = "1";

        messageMonitoringServiceDelegate.deleteMessageNotInFinalStatus(messageId);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId);
        verify(userMessageService).deleteMessageNotInFinalStatus(messageId, MSHRole.SENDING);
    }
}
