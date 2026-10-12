package eu.domibus.core.message.pull;

import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Thomas Dussart
 * @since 3.3.3
 * <p>
 * {@inheritDoc}
 */
@Service
public class PullMessageStateServiceImpl implements PullMessageStateService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PullMessageStateServiceImpl.class);

    @Autowired
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Autowired
    protected UserMessageLogDefaultService userMessageLogService;

    @Autowired
    protected UpdateRetryLoggingService updateRetryLoggingService;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expirePullMessage(final String messageId) {
        LOG.debug("Message:[{}] expired.", messageId);
        final UserMessageLog userMessageLog = userMessageLogService.findByMessageId(messageId, MSHRole.SENDING);
        if (userMessageLog == null) {
            throw new MessageNotFoundException(messageId);
        }
        rawEnvelopeLogDao.deleteUserMessageRawEnvelope(userMessageLog.getEntityId());
        sendFailed(userMessageLog, userMessageLog.getUserMessage());
    }

    @Override
    @Transactional
    public void sendFailed(final UserMessageLog userMessageLog, UserMessage userMessage) {
        if (userMessageLog == null) {
            LOG.warn("Could not mark message as failed: userMessageLog is null");
            return;
        }
        if (userMessage == null) {
            LOG.warn("Could not set message as failed because no userMessage was found");
            return;
        }

        UserMessageDefaultService.setMDCContext(userMessage);
        LOG.debug("Setting [{}] message as failed", userMessage.getMessageId());

        updateRetryLoggingService.messageFailed(userMessage, userMessageLog);
    }

    /**
     * {@inheritDoc}
     */
    @Transactional
    @Override
    public void reset(final UserMessageLog userMessageLog, UserMessage userMessage) {
        userMessageLogService.updateUserMessageStatus(userMessage, userMessageLog, MessageStatus.READY_TO_PULL);

        // Note: UserMessageLog is a Hibernate managed entity retrieved in an upper method which is also marked as transactional.
        // We don't need to explicitly update it here, it will be automatically updated when the transaction is committed.
    }


}
