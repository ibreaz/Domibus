package eu.domibus.core.message.pull;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.*;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.ReceptionAwareness;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pulling.PullRequestDao;
import eu.domibus.core.scheduler.ReprogrammableService;
import javax.jms.Queue;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;
import javax.jms.Queue;
import java.sql.Timestamp;
import java.util.Date;

import static eu.domibus.jms.spi.InternalJMSConstants.PULL_MESSAGE_QUEUE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PullMessageServiceImplTest {

    @Mock
    @Qualifier(PULL_MESSAGE_QUEUE)
    private Queue pullMessageQueue;

    @Mock
    protected JMSManager jmsManager;

    @Mock
    protected PullRequestDao pullRequestDao;

    @Mock
    protected PullFrequencyHelper pullFrequencyHelper;

    @Mock
    protected MessageIdGenerator messageIdGenerator;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    private PullMessageStateService pullMessageStateService;

    @Mock
    ResponseHandler responseHandler;

    @Mock
    private UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    private MessagingLockDao messagingLockDao;

    @Mock
    private UserMessageLogDefaultService userMessageLogService;

    @Mock
    private UserMessageService userMessageService;

    @Mock
    private MessageRetentionDefaultService messageRetentionService;

    @Mock
    private MessageStatusDao messageStatusDao;

    @Mock
    private ReprogrammableService reprogrammableService;

    @Mock
    private ErrorLogService errorLogService;

    @Spy
    @InjectMocks
    private PullMessageServiceImpl pullMessageService;


    @Test
    public void delete() {
        String messageId = "messageId";
        pullMessageService.deletePullMessageLock(messageId);
        verify(messagingLockDao).delete(messageId);
    }

    @Test
    public void getPullMessageIdFirstAttempt(@Mock final PullMessageId pullMessageId) {
        final String initiator = "initiator";
        final String mpc = "mpc";
        final String messageId = "messageId";
        when(messagingLockDao.getNextPullMessageToProcess(initiator, mpc)).thenReturn(pullMessageId);
        when(pullMessageId.getMessageId()).thenReturn(messageId);
        when(pullMessageId.getState()).thenReturn(PullMessageState.FIRST_ATTEMPT);
        final String returnedMessageId = pullMessageService.getPullMessageId(initiator, mpc);
        assertEquals(messageId, returnedMessageId);
        verify(pullMessageStateService, never()).expirePullMessage(messageId);

    }

    @Test
    public void getPullMessageIdExpired(@Mock final PullMessageId pullMessageId, @Mock UserMessage userMessageStaled) {
        final String initiator = "initiator";
        final String mpc = "mpc";
        final String messageId = "messageId";
        when(messagingLockDao.getNextPullMessageToProcess(initiator, mpc)).thenReturn(pullMessageId);
        when(pullMessageId.getMessageId()).thenReturn(messageId);
        when(pullMessageId.getState()).thenReturn(PullMessageState.EXPIRED);
        when(userMessageStaled.getMessageId()).thenReturn(messageId);
        when(userMessageService.getByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessageStaled);

        final String returnedMessageId = pullMessageService.getPullMessageId(initiator, mpc);
        assertNull(returnedMessageId);
        verify(pullMessageStateService).expirePullMessage(messageId);

    }

    @Test
    public void getPullMessageIdRetry(@Mock final PullMessageId pullMessageId,
            @Mock UserMessage userMessage) {
        final String initiator = "initiator";
        final String mpc = "mpc";
        final String messageId = "messageId";
        final long id = 99;
        when(messagingLockDao.getNextPullMessageToProcess(initiator, mpc)).thenReturn(pullMessageId);
        when(pullMessageId.getMessageId()).thenReturn(messageId);
        when(pullMessageId.getState()).thenReturn(PullMessageState.RETRY);
        when(userMessage.getEntityId()).thenReturn(id);
        when(userMessageService.getByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessage);
        final String returnedMessageId = pullMessageService.getPullMessageId(initiator, mpc);
        assertEquals(messageId, returnedMessageId);
        verify(userMessageService).getByMessageId(messageId, MSHRole.SENDING);
        verify(rawEnvelopeLogDao).deleteUserMessageRawEnvelope(id);

    }


    @Test
    public void addPullMessageLock(@Mock final UserMessage userMessage,
            @Mock final UserMessageLog messageLog) {
        final String partyId = "partyId";
        final String messageId = "messageId";
        final String mpc = "mpc";
        final Date staledDate = new Date();
        final LegConfiguration legConfiguration = new LegConfiguration();
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(userMessage.getMpcValue()).thenReturn(mpc);
        when(messageLog.getNextAttempt()).thenReturn(null);
        when(updateRetryLoggingService.getMessageExpirationDate(messageLog, legConfiguration)).thenReturn(staledDate);

        pullMessageService.addPullMessageLock(userMessage, partyId, legConfiguration, messageLog);

        ArgumentCaptor<MessagingLock> lockCaptor = ArgumentCaptor.forClass(MessagingLock.class);
        verify(messagingLockDao).save(lockCaptor.capture());
        MessagingLock messagingLock = lockCaptor.getValue();
        assertEquals(StringUtils.lowerCase(partyId), messagingLock.getInitiator());
        assertEquals(mpc, messagingLock.getMpc());
        assertEquals(messageId, messagingLock.getMessageId());
        assertEquals(staledDate, messagingLock.getStaled());
        assertNotNull(messagingLock.getNextAttempt());
    }

    @Test
    @Disabled("EDELIVERY-6896 Fails on bamboo")
    public void waitingForCallExpired(
            @Mock final MessagingLock lock,
            @Mock final LegConfiguration legConfiguration,
            @Mock final UserMessageLog userMessageLog,
            @Mock final UserMessage userMessage,
            @Mock final Timestamp timestamp) {

        String messageId = "123";

        when(userMessage.getMessageId()).thenReturn(messageId);

        when(messagingLockDao.findMessagingLockForMessageId(messageId)).thenReturn(lock);

        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(true);
        pullMessageService.waitingForCallBack(userMessage, legConfiguration, userMessageLog, lock);
        verify(pullMessageStateService).sendFailed(userMessageLog, userMessage);
        verify(reprogrammableService).removeRescheduleInfo(lock);
        verify(lock).setMessageState(MessageState.DEL);
        verify(messagingLockDao).save(lock);
        verify(userMessageLogDao, never()).update(userMessageLog);
    }

    @Test
    @Disabled("EDELIVERY-6896 Fails on bamboo")
    public void waitingForCallBackWithAttempt(
            @Mock final MessagingLock lock,
            @Mock final LegConfiguration legConfiguration,
            @Mock final UserMessageLog userMessageLog,
            @Mock final UserMessage userMessage,
            @Mock final Timestamp timestamp,
            @Mock MessageStatusEntity messageStatusEntity) {

        when(messagingLockDao.findMessagingLockForMessageId(userMessage.getMessageId())).thenReturn(lock);

        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(false);

        pullMessageService.waitingForCallBack(userMessage, legConfiguration, userMessageLog, lock);
        verify(lock).setMessageState(MessageState.WAITING);
        verify(lock).setSendAttempts(userMessageLog.getSendAttempts());
        verify(reprogrammableService).setRescheduleInfo(lock, userMessageLog.getNextAttempt());
        verify(messagingLockDao).save(lock);
        verify(userMessageLogDao).update(userMessageLog);
        verify(legConfiguration).getReceptionAwareness();
        verify(userMessageLog).getSendAttemptsMax();
        verify(timestamp).toString();

        verify(userMessageLogService).updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.WAITING_FOR_RECEIPT);

        verify(updateRetryLoggingService).updateMessageLogNextAttemptDate(userMessage.getMessageId(), legConfiguration, userMessageLog);
    }

    @Test
    public void hasAttemptsLeftTrueBecauseOfSendAttempt(@Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration,
            @Mock final ReceptionAwareness receptionAwareness) {
        when(userMessageLog.getSendAttempts()).thenReturn(1);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(2);
        when(legConfiguration.getReceptionAwareness()).thenReturn(receptionAwareness);
        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(false);
        assertTrue(pullMessageService.attemptNumberLeftIsLowerOrEqualThenMaxAttempts(userMessageLog, legConfiguration));
    }

    @Test
    public void hasAttemptsLeftFalseBecauseOfSendAttempt(@Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration) {
        when(userMessageLog.getSendAttempts()).thenReturn(3);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(2);
        assertFalse(pullMessageService.attemptNumberLeftIsLowerOrEqualThenMaxAttempts(userMessageLog, legConfiguration));
        verify(updateRetryLoggingService, never()).getScheduledStartTime(userMessageLog);
    }

    @Test
    public void equalAttemptsButNotExpired(@Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration,
            @Mock final ReceptionAwareness receptionAwareness) {
        when(userMessageLog.getSendAttempts()).thenReturn(2);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(2);
        when(legConfiguration.getReceptionAwareness()).thenReturn(receptionAwareness);
        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(false);
        final boolean actual = pullMessageService.attemptNumberLeftIsLowerOrEqualThenMaxAttempts(userMessageLog, legConfiguration);
        assertTrue(actual);
    }

    @Test
    public void equalAttemptsButExpired(@Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration) {
        when(userMessageLog.getSendAttempts()).thenReturn(2);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(2);
        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(true);
        final boolean actual = pullMessageService.attemptNumberLeftIsLowerOrEqualThenMaxAttempts(userMessageLog, legConfiguration);
        assertFalse(actual);
    }

    @Test
    public void pullFailedOnRequestWithNoAttempt(@Mock final MessagingLock lock,
            @Mock final LegConfiguration legConfiguration,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog) {

        final String messageID = "123456";

        when(userMessage.getMessageId()).thenReturn(messageID);

        when(messagingLockDao.findMessagingLockForMessageId(userMessage.getMessageId())).thenReturn(lock);

        doReturn(false).when(pullMessageService).attemptNumberLeftIsStrictlyLowerThanMaxAttempts(userMessageLog, legConfiguration);

        when(userMessageLog.getSendAttempts()).thenReturn(1);

        pullMessageService.pullFailedOnRequest(userMessage, legConfiguration, userMessageLog, lock);

        InOrder inOrder = inOrder(reprogrammableService, lock, pullMessageStateService, messagingLockDao);
        inOrder.verify(reprogrammableService).removeRescheduleInfo(lock);
        inOrder.verify(lock).setMessageState(MessageState.DEL);
        inOrder.verify(pullMessageStateService).sendFailed(userMessageLog, userMessage);
        inOrder.verify(messagingLockDao).save(lock);
    }

    @Test
    public void pullFailedOnRequestWithAttempt(@Mock final MessagingLock lock,
            @Mock final UserMessage userMessage,
            @Mock final LegConfiguration legConfiguration,
            @Mock final UserMessageLog userMessageLog) {

        final String messageID = "123456";
        final Date nextAttempt = new Date(1528110891749L);
        when(userMessage.getMessageId()).thenReturn(messageID);
        when(messagingLockDao.findMessagingLockForMessageId(messageID)).thenReturn(lock);
        doReturn(true).when(pullMessageService).attemptNumberLeftIsStrictlyLowerThanMaxAttempts(userMessageLog, legConfiguration);
        when(userMessageLog.getSendAttempts()).thenReturn(3);
        when(userMessageLog.getNextAttempt()).thenReturn(nextAttempt);

        pullMessageService.pullFailedOnRequest(userMessage, legConfiguration, userMessageLog, lock);

        InOrder inOrder = inOrder(updateRetryLoggingService, lock, reprogrammableService, messagingLockDao);
        inOrder.verify(updateRetryLoggingService).saveAndNotify(userMessage, MessageStatus.READY_TO_PULL, userMessageLog);
        inOrder.verify(lock).setMessageState(MessageState.READY);
        inOrder.verify(lock).setSendAttempts(3);
        inOrder.verify(reprogrammableService).setRescheduleInfo(lock, nextAttempt);
        inOrder.verify(messagingLockDao).save(lock);
    }

    @Test
    public void pullFailedOnReceiptWithAttemptLeft(@Mock final LegConfiguration legConfiguration,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog) {
        final String messageID = "123456";
        when(userMessage.getMessageId()).thenReturn(messageID);
        doReturn(true).when(pullMessageService).attemptNumberLeftIsStrictlyLowerThanMaxAttempts(userMessageLog, legConfiguration);
        pullMessageService.pullFailedOnReceipt(userMessage, legConfiguration, userMessageLog);
        verify(pullMessageStateService).reset(userMessageLog, userMessage);
    }

    @Test
    public void pullFailedOnReceiptWithNoAttemptLeft(@Mock final LegConfiguration legConfiguration,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog) {
        final String messageID = "123456";
        when(userMessage.getMessageId()).thenReturn(messageID);
        doReturn(false).when(pullMessageService).attemptNumberLeftIsStrictlyLowerThanMaxAttempts(userMessageLog, legConfiguration);
        pullMessageService.pullFailedOnReceipt(userMessage, legConfiguration, userMessageLog);
        verify(pullMessageStateService).sendFailed(userMessageLog, userMessage);
    }
}
