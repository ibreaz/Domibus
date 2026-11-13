package eu.domibus.core.ebms3.sender;


import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptStatus;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.jms.recovery.JmsPostCommitException;
import eu.domibus.core.jms.recovery.JmsRecoveryPolicy;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.ErrorHandler;

import java.sql.Timestamp;

/**
 * @author idragusa
 * @since 4.2.2
 */

@Service
public class MessageSenderErrorHandler implements ErrorHandler {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSenderErrorHandler.class);

    private final UserMessageDao userMessageDao;

    private final UserMessageLogDao userMessageLogDao;

    private final PModeProvider pModeProvider;

    private final UpdateRetryLoggingService updateRetryLoggingService;

    private final JmsRecoveryPolicy jmsRecoveryPolicy;

    private final JmsRecoveryService jmsRecoveryService;

    public MessageSenderErrorHandler(UserMessageDao userMessageDao,
                                     UserMessageLogDao userMessageLogDao,
                                     PModeProvider pModeProvider,
                                     UpdateRetryLoggingService updateRetryLoggingService,
                                     JmsRecoveryPolicy jmsRecoveryPolicy,
                                     JmsRecoveryService jmsRecoveryService) {
        this.userMessageDao = userMessageDao;
        this.userMessageLogDao = userMessageLogDao;
        this.pModeProvider = pModeProvider;
        this.updateRetryLoggingService = updateRetryLoggingService;
        this.jmsRecoveryPolicy = jmsRecoveryPolicy;
        this.jmsRecoveryService = jmsRecoveryService;
    }

    @Override
    public void handleError(Throwable t) {
        String messageId = LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID);
        // Apply this protection only when recovery is enabled so disabling it restores the previous error handling.
        if (t instanceof JmsPostCommitException && jmsRecoveryPolicy.isRecoveryEnabled()) {
            LOG.warn("JMS notification failed after database commit for message [{}]; preserving committed status and send attempts",
                    messageId, t);
            return;
        }
        LOG.warn("Handling dispatch error for message [{}]", messageId, t);

        final UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
        if (userMessage == null) {
            LOG.error("Could not find the user message with message id [{}]", messageId);
            return;
        }

        ProcessingType processingType = ProcessingType.PUSH;
        if (userMessage.isSourceMessage()) {
            // for split-and-join source messages, the processingType is not necessarily PUSH, so we need to retrieve it from the UserMessageLog
            UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
            if (userMessageLog == null) {
                LOG.error("Could not find the user message log for message id [{}] with entity id [{}]", messageId, userMessage.getEntityId());
            } else {
                processingType = userMessageLog.getProcessingType();
            }
        }

        UserMessageDefaultService.setMDCContext(userMessage);
        MessageAttempt attempt = new MessageAttempt();
        attempt.setMessageId(messageId);
        attempt.setStartDate(new Timestamp(System.currentTimeMillis()));
        attempt.setStatus(MessageAttemptStatus.ERROR);
        attempt.setError(t.getMessage());


        final LegConfiguration legConfiguration;
        try {
            legConfiguration = pModeProvider.getLegConfiguration(userMessage, MSHRole.SENDING, processingType);
        } catch (final EbMS3Exception e) {
            LOG.error("Could not get the pMode key for sending message [{}]", messageId, e);
            return;
        }

        LOG.warn("Updating the retry logging for message [{}]", messageId);
        try {
            jmsRecoveryService.executeWithJmsRecovery(messageId,
                    () -> updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, legConfiguration, attempt, t),
                    failure -> LOG.warn("JMS notification commit failed after retry logging committed for message [{}]; preserving committed status and send attempts",
                            messageId, failure));
        } catch (Exception e) {
            // NOTE: just log the exception here
            // we don't want the errorHandler of a Message listener container to fail:
            // if it fails, the listener gets recreated while potentially processing another message
            LOG.error("Could not update the retry logging for message [{}] with leg [{}]", messageId, legConfiguration.getName(), e);
        }
    }
}
