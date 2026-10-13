package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageStatusEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.jms.recovery.JmsRecoveryCapture;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.scheduler.ReprogrammableService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;

import java.util.Date;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class UpdateRetryLoggingServiceAcknowledgedTest {
    private UserMessageLogDao userMessageLogDao;

    private UserMessageLogDefaultService userMessageLogDefaultService;

    private MessageAttemptService messageAttemptService;

    private BackendNotificationService backendNotificationService;

    private DomibusPropertyProvider domibusPropertyProvider;

    private UpdateRetryLoggingService updateRetryLoggingService;

    private UserMessage userMessage;

    private UserMessageLog userMessageLog;

    @BeforeEach
    void setup() {
        userMessageLogDao = mock(UserMessageLogDao.class);
        userMessageLogDefaultService = mock(UserMessageLogDefaultService.class);
        messageAttemptService = mock(MessageAttemptService.class);
        backendNotificationService = mock(BackendNotificationService.class);
        domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_JMS_RECOVERY_ENABLED)).thenReturn(true);
        updateRetryLoggingService = spy(new UpdateRetryLoggingService(backendNotificationService, userMessageLogDao, userMessageLogDefaultService,
                domibusPropertyProvider, mock(UserMessageRawEnvelopeDao.class),
                mock(UserMessageService.class), messageAttemptService, mock(PModeProvider.class),
                mock(MessageRetentionDefaultService.class), mock(MessageGroupDao.class),
                mock(MessageStatusDao.class), mock(ReprogrammableService.class), mock(JmsRecoveryCapture.class)));
        userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        when(userMessage.getEntityId()).thenReturn(123L);
        userMessageLog = new UserMessageLog();
        userMessageLog.setUserMessage(userMessage);
        userMessageLog.setSendAttempts(1);
        userMessageLog.setSendAttemptsMax(5);
        userMessageLog.setReceived(new Date());
        userMessageLog.setScheduled(new Date(1000));
        userMessageLog.setNextAttempt(new Date(2000));
        when(userMessageLogDao.findByEntityId(123L)).thenReturn(userMessageLog);
    }

    @Test
    void bothAcknowledgedStatesPreserveAttemptsSchedulingAndNotifications() {
        for (MessageStatus status : new MessageStatus[]{MessageStatus.ACKNOWLEDGED, MessageStatus.ACKNOWLEDGED_WITH_WARNING}) {
            setStatus(status);
            updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, null, new MessageAttempt(),
                    new SynchedLocalTransactionFailedException("commit failed", new jakarta.jms.JMSException("failover")));
            assertEquals(status, userMessageLog.getMessageStatus());
            assertEquals(1, userMessageLog.getSendAttempts());
            assertEquals(new Date(1000), userMessageLog.getScheduled());
            assertEquals(new Date(2000), userMessageLog.getNextAttempt());
        }
        verify(userMessageLogDao, never()).update(any());
        verifyNoInteractions(userMessageLogDefaultService, messageAttemptService, backendNotificationService);
    }

    @Test
    void genuineFailedTransmissionStillUpdatesRetryAndAttemptHistory() {
        setStatus(MessageStatus.SEND_ENQUEUED);
        LegConfiguration leg = mock(LegConfiguration.class);
        doReturn(true).when(updateRetryLoggingService).hasAttemptsLeft(userMessageLog, leg);
        doNothing().when(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, leg, MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        MessageAttempt attempt = new MessageAttempt();
        updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, leg, attempt, new IllegalStateException("connection refused"));
        assertEquals(2, userMessageLog.getSendAttempts());
        assertNull(userMessageLog.getScheduled());
        verify(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, leg, MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        verify(userMessageLogDao).update(userMessageLog);
        verify(messageAttemptService).createAndUpdateEndDate(attempt);
    }

    @ParameterizedTest
    @EnumSource(value = MessageStatus.class, names = {"ACKNOWLEDGED", "ACKNOWLEDGED_WITH_WARNING"})
    void disabledRecoveryRestoresRetryHandlingForAcknowledgedMessages(MessageStatus status) {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_JMS_RECOVERY_ENABLED)).thenReturn(false);
        setStatus(status);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        doReturn(true).when(updateRetryLoggingService).hasAttemptsLeft(userMessageLog, legConfiguration);
        doNothing().when(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, legConfiguration,
                MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        MessageAttempt messageAttempt = new MessageAttempt();

        updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, legConfiguration, messageAttempt,
                new SynchedLocalTransactionFailedException("commit failed", new jakarta.jms.JMSException("failover")));

        assertEquals(2, userMessageLog.getSendAttempts());
        assertNull(userMessageLog.getScheduled());
        verify(updateRetryLoggingService).updateNextAttemptAndNotify(userMessage, legConfiguration,
                MessageStatus.WAITING_FOR_RETRY, userMessageLog);
        verify(userMessageLogDao).update(userMessageLog);
        verify(messageAttemptService).createAndUpdateEndDate(messageAttempt);
    }

    private void setStatus(MessageStatus status) {
        MessageStatusEntity entity = new MessageStatusEntity();
        entity.setMessageStatus(status);
        userMessageLog.setMessageStatus(entity);
    }
}
