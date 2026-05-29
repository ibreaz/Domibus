package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.scheduler.ReprogrammableService;
import org.junit.jupiter.api.Disabled;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Date;

import static eu.domibus.api.model.ProcessingType.PUSH;
import static eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService.MESSAGE_EXPIRATION_DELAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class UpdateRetryLoggingServiceTest {

    private static final int RETRY_TIMEOUT_IN_MINUTES = 60;

    private static final int RETRY_COUNT = 4;

    private static final long SYSTEM_DATE_IN_MILLIS_FIRST_OF_JANUARY_2016 = 1451602800000L; //This is the reference time returned by System.correctTImeMillis() mock

    private static final long FIVE_MINUTES_BEFORE_FIRST_OF_JANUARY_2016 = SYSTEM_DATE_IN_MILLIS_FIRST_OF_JANUARY_2016 - (60 * 5 * 1000);

    private static final long ONE_HOUR_BEFORE_FIRST_OF_JANUARY_2016 = SYSTEM_DATE_IN_MILLIS_FIRST_OF_JANUARY_2016 - (60 * 60 * 1000);

    @InjectMocks
    private UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private UserMessageLogDefaultService messageLogService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    MessageAttemptService messageAttemptService;

    @Mock
    MessageRetentionDefaultService messageRetentionService;

    @Mock
    private ReprogrammableService reprogrammableService;


    /**
     * Max retries limit reached
     * Timeout limit not reached
     * Notification is enabled
     * Expected result: MessageLogDao#setAsNotified() is called
     * MessageLogDao#setMessageAsSendFailure is called
     * MessagingDao#clearPayloadData() is called
     *
     */
    @Test
    public void testUpdateRetryLogging_maxRetriesReachedNotificationEnabled_ExpectedMessageStatus() {
        final long entityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);

        when(userMessage.getEntityId()).thenReturn(entityId);
        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(userMessageLog);
        when(updateRetryLoggingService.hasAttemptsLeft(userMessageLog, legConfiguration)).thenReturn(false);
        doNothing().when(updateRetryLoggingService).messageFailed(userMessage, userMessageLog, PUSH);
        doNothing().when(updateRetryLoggingService).getScheduledStartDate(userMessageLog);
        when(userMessageLog.getRestored()).thenReturn(null);

        updateRetryLoggingService.updateRetryLogging(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, null, null);

        verify(userMessageLogDao).update(userMessageLog);
        verify(updateRetryLoggingService).messageFailed(userMessage, userMessageLog, PUSH);
    }


    /**
     * Message was restored
     * NextAttempt is set correctly
     */
    @Test
    public void testUpdateRetryLogging_Restored() {
        final long entityId = 123;
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);

        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(userMessageLog);
        when(userMessageLog.getSendAttempts()).thenReturn(2);

        UserMessage userMessage = mock(UserMessage.class);
        when(userMessage.getEntityId()).thenReturn(entityId);
        updateRetryLoggingService.updateRetryLogging(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, null, null);

        verify(userMessageLog).setSendAttempts(3);
    }

    /**
     * Restored message should be marked as SEND_FAILURE
     */
    @Test
    public void testUpdateRetryLogging_Restored_MarkedAsSendFailure() {
        final long entityId = 123L;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);

        when(userMessage.getEntityId()).thenReturn(entityId);
        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(userMessageLog);
        when(userMessageLog.getSendAttempts()).thenReturn(1);
        when(userMessageLog.getRestored()).thenReturn(new Date());

        updateRetryLoggingService.updateRetryLogging(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, null, null);

        verify(userMessageLogDao).update(userMessageLog);
        verify(messageLogService).setMessageAsSendFailure(userMessage, userMessageLog);
    }

    @Test
    public void testUpdateMessageLogNextAttemptDateForRestoredMessage() {
        LegConfiguration legConfiguration = mock(LegConfiguration.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        when(userMessageLog.getNextAttempt()).thenReturn(new Date(FIVE_MINUTES_BEFORE_FIRST_OF_JANUARY_2016));
        when(legConfiguration.getReceptionAwareness().getStrategy().getAlgorithm()).thenReturn(RetryStrategy.CONSTANT.getAlgorithm());
        when(legConfiguration.getReceptionAwareness().getRetryTimeout()).thenReturn(RETRY_TIMEOUT_IN_MINUTES);
        when(legConfiguration.getReceptionAwareness().getRetryCount()).thenReturn(RETRY_COUNT);
        when(domibusPropertyProvider.getLongProperty(MESSAGE_EXPIRATION_DELAY)).thenReturn(10L);

        updateRetryLoggingService.updateMessageLogNextAttemptDate(legConfiguration, userMessageLog);

        verify(reprogrammableService).setRescheduleInfo(eq(userMessageLog), any(Date.class));
        verify(userMessageLog).getSendAttempts();
        verify(userMessageLog).getSendAttemptsMax();
        verify(userMessageLog).getUserMessage();
    }

    /**
     * Max retries limit reached
     * Notification is disabled
     * Clear payload is default (false)
     * Expected result: MessagingDao#clearPayloadData is not called
     * MessageLogDao#setMessageAsSendFailure is called
     * MessageLogDao#setAsNotified() is not called
     */
    @Test
    public void testUpdateRetryLogging_maxRetriesReachedNotificationDisabled_ExpectedMessageStatus_ClearPayloadDisabled() {
        final long entityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);

        when(userMessageLog.getSendAttempts()).thenReturn(2);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(3);
        when(userMessage.getEntityId()).thenReturn(entityId);
        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(userMessageLog);

        updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, legConfiguration, null, null);

        verify(messageLogService).setMessageAsSendFailure(userMessage, userMessageLog);
        verify(userMessageLogDao, never()).setAsNotified(userMessageLog);
    }

    /**
     * Max retries limit not reached
     * Timeout limit reached
     * Notification is enabled
     * Expected result: MessagingDao#clearPayloadData is called
     * MessageLogDao#setMessageAsSendFailure is called
     * MessageLogDao#setAsNotified() is called
     */
    @Test
    public void testUpdateRetryLogging_timeoutNotificationEnabled_ExpectedMessageStatus() {
        long userMessageEntityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        NotificationStatusEntity notificationStatus = mock(NotificationStatusEntity.class);

        when(userMessageLog.getSendAttempts()).thenReturn(0);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(3);
        when(userMessageLog.getNotificationStatus()).thenReturn(notificationStatus);
        when(userMessage.getEntityId()).thenReturn(userMessageEntityId);
        when(userMessageLogDao.findByEntityId(userMessageEntityId)).thenReturn(userMessageLog);

        updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, legConfiguration, null, null);

        verify(messageLogService).setMessageAsSendFailure(userMessage, userMessageLog);
        verify(messageRetentionService).deletePayloadOnSendFailure(userMessage, userMessageLog);
    }


    /**
     * Max retries limit not reached
     * Timeout limit reached
     */
    @Test
    public void testUpdateRetryLogging_timeoutNotificationDisabled_ExpectedMessageStatus() {
        int retryTimeout = 1;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);

        when(userMessageLog.getSendAttempts()).thenReturn(0);
        when(userMessageLog.getSendAttemptsMax()).thenReturn(3);
        when(legConfiguration.getReceptionAwareness().getRetryTimeout()).thenReturn(retryTimeout);
        when(updateRetryLoggingService.getScheduledStartTime(userMessageLog)).thenReturn(ONE_HOUR_BEFORE_FIRST_OF_JANUARY_2016);

        Assertions.assertFalse(updateRetryLoggingService.hasAttemptsLeft(userMessageLog, legConfiguration));
    }

    @Test
    public void testUpdateRetryLogging_success_ExpectedMessageStatus() {
        long userMessageEntityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        MessageAttempt messageAttempt = mock(MessageAttempt.class);

        when(userMessage.getEntityId()).thenReturn(userMessageEntityId);
        when(userMessageLogDao.findByEntityId(userMessageEntityId)).thenReturn(userMessageLog);
        when(updateRetryLoggingService.hasAttemptsLeft(userMessageLog, legConfiguration)).thenReturn(true);
        when(userMessage.isTestMessage()).thenReturn(false);
        doNothing().when(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        when(userMessageLog.getRestored()).thenReturn(null);

        updateRetryLoggingService.updateRetryLogging(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, messageAttempt, null);

        verify(userMessageLogDao).update(userMessageLog);
        verify(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, legConfiguration, MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        verify(messageAttemptService).createAndUpdateEndDate(messageAttempt);
    }

    @Test
    public void testMessageExpirationDate() {
        final int timeOutInMin = 10; // in minutes
        final long timeOutInMillis = 60000L * timeOutInMin;
        final long restoredTime = System.currentTimeMillis();
        final Date expectedDate = new Date(restoredTime + timeOutInMillis);

        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class, RETURNS_DEEP_STUBS);
        when(legConfiguration.getReceptionAwareness().getRetryTimeout()).thenReturn(timeOutInMin);
        when(userMessageLog.getRestored()).thenReturn(new Date(restoredTime));

        Date messageExpirationDate = updateRetryLoggingService.getMessageExpirationDate(userMessageLog, legConfiguration);

        assertEquals(expectedDate, messageExpirationDate);
    }

    @Test
    public void testMessageExpirationDateInTheFarFuture() {
        final int timeOutInMin = 90 * 24 * 60; // 90 days in minutes
        final long timeOutInMillis = 60000L * timeOutInMin;
        final long restoredTime = System.currentTimeMillis();
        final Date expectedDate = new Date(restoredTime + timeOutInMillis);

        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class, RETURNS_DEEP_STUBS);
        when(legConfiguration.getReceptionAwareness().getRetryTimeout()).thenReturn(timeOutInMin);
        when(userMessageLog.getRestored()).thenReturn(new Date(restoredTime));
        Date messageExpirationDate = updateRetryLoggingService.getMessageExpirationDate(userMessageLog, legConfiguration);

        assertEquals(expectedDate, messageExpirationDate);
    }

    @Test
    public void testIsExpired() {
        long delay = 10;
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(domibusPropertyProvider.getLongProperty(MESSAGE_EXPIRATION_DELAY)).thenReturn(delay);
        when(updateRetryLoggingService.getMessageExpirationDate(userMessageLog, legConfiguration)).thenReturn(new Date(SYSTEM_DATE_IN_MILLIS_FIRST_OF_JANUARY_2016 - delay - 100));

        boolean result = updateRetryLoggingService.isExpired(legConfiguration, userMessageLog);
        assertTrue(result);
    }

    @Test
    public void test_failIfExpired_MessageExpired_NotSourceMessage() {
        long userMessageEntityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setSendAttempts(2);
        userMessageLog.setSendAttemptsMax(3);
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.WAITING_FOR_RETRY);
        userMessageLog.setMessageStatus(messageStatus);
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setName("myLegConfiguration");

        when(userMessage.getEntityId()).thenReturn(userMessageEntityId);
        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(true);
        doNothing().when(updateRetryLoggingService).messageFailed(userMessage, userMessageLog, PUSH);
        doNothing().when(updateRetryLoggingService).setMessageFailed(userMessage, userMessageLog);

        boolean result = updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
        Assertions.assertTrue(result);

        verify(updateRetryLoggingService).messageFailed(userMessage, userMessageLog, PUSH);
        verify(updateRetryLoggingService).setMessageFailed(userMessage, userMessageLog);
    }

    @Test
    public void test_failIfExpired_MessageNotExpired_NotSourceMessage() {
        long userMessageEntityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setSendAttempts(2);
        userMessageLog.setSendAttemptsMax(3);
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.WAITING_FOR_RETRY);
        userMessageLog.setMessageStatus(messageStatus);
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setName("myLegConfiguration");

        when(userMessage.getEntityId()).thenReturn(userMessageEntityId);
        when(userMessage.getMessageId()).thenReturn("some id");
        when(updateRetryLoggingService.isExpired(legConfiguration, userMessageLog)).thenReturn(false);

        boolean result = updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
        Assertions.assertFalse(result);
    }

    @Test
    public void setSourceMessageAsFailed_null() {
        final long entityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        when(userMessage.getEntityId()).thenReturn(entityId);
        when(userMessage.getMessageId()).thenReturn("some id");
        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(null);

        updateRetryLoggingService.setSourceMessageAsFailed(userMessage);
    }

    @Test
    public void setSourceMessageAsFailed() {
        final long entityId = 123;
        UserMessage userMessage = mock(UserMessage.class);
        UserMessageLog messageLog = mock(UserMessageLog.class);
        when(userMessage.getEntityId()).thenReturn(entityId);
        when(userMessageLogDao.findByEntityId(entityId)).thenReturn(messageLog);

        updateRetryLoggingService.setSourceMessageAsFailed(userMessage);

        verify(updateRetryLoggingService, times(1)).messageFailed(userMessage, messageLog, PUSH);
    }

}
