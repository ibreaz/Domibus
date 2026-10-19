package eu.domibus.core.ebms3.sender;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptStatus;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.jms.recovery.JmsPostCommitException;
import eu.domibus.core.jms.recovery.JmsRecoveryPolicy;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import jakarta.jms.JMSException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;

import java.util.Map;

import static eu.domibus.logging.DomibusLogger.MDC_MESSAGE_ID;
import static eu.domibus.logging.DomibusLogger.MDC_PROPERTY_PREFIX;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class MessageSenderErrorHandlerTest {

    @ParameterizedTest
    @CsvSource({"true,true", "false,true", "true,false", "false,false"})
    void onlyEnabledRecoveryProtectsPostCommitFailures(boolean recoveryEnabled, boolean postCommitFailure) throws EbMS3Exception {
        UserMessageDao userMessageDao = mock(UserMessageDao.class);
        UserMessageLogDao userMessageLogDao = mock(UserMessageLogDao.class);
        PModeProvider pModeProvider = mock(PModeProvider.class);
        UpdateRetryLoggingService updateRetryLoggingService = mock(UpdateRetryLoggingService.class);
        JmsRecoveryPolicy jmsRecoveryPolicy = mock(JmsRecoveryPolicy.class);
        JmsRecoveryService jmsRecoveryService = mock(JmsRecoveryService.class);
        doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(anyString(), any(Runnable.class), any());
        when(jmsRecoveryPolicy.isRecoveryEnabled()).thenReturn(recoveryEnabled);
        MessageSenderErrorHandler messageSenderErrorHandler = new MessageSenderErrorHandler(userMessageDao, userMessageLogDao, pModeProvider,
                updateRetryLoggingService, jmsRecoveryPolicy, jmsRecoveryService);
        SynchedLocalTransactionFailedException commitFailure = new SynchedLocalTransactionFailedException("commit failed", new JMSException("failover"));
        Throwable failure = postCommitFailure ? new JmsPostCommitException(commitFailure) : commitFailure;
        String messageId = "recovery-toggle@domibus.eu";
        Map<String, String> originalContext = MDC.getCopyOfContextMap();
        try {
            MDC.put(MDC_PROPERTY_PREFIX + MDC_MESSAGE_ID, messageId);
            if (recoveryEnabled && postCommitFailure) {
                messageSenderErrorHandler.handleError(failure);
                verifyNoInteractions(userMessageDao, userMessageLogDao, pModeProvider, updateRetryLoggingService, jmsRecoveryService);
                return;
            }

            UserMessage userMessage = new UserMessage();
            userMessage.setMessageId(messageId);
            LegConfiguration legConfiguration = new LegConfiguration();
            when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessage);
            when(pModeProvider.getLegConfiguration(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(legConfiguration);

            messageSenderErrorHandler.handleError(failure);

            ArgumentCaptor<MessageAttempt> messageAttempt = ArgumentCaptor.forClass(MessageAttempt.class);
            verify(updateRetryLoggingService).updatePushedMessageRetryLogging(eq(userMessage), eq(legConfiguration), messageAttempt.capture(), same(failure));
            assertEquals(messageId, messageAttempt.getValue().getMessageId());
            assertEquals(MessageAttemptStatus.ERROR, messageAttempt.getValue().getStatus());
            assertEquals(failure.getMessage(), messageAttempt.getValue().getError());
        } finally {
            MDC.clear();
            if (originalContext != null) {
                MDC.setContextMap(originalContext);
            }
        }
    }
}
