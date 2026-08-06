package eu.domibus.core.message.reliability;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.message.splitandjoin.SplitAndJoinService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Thomas Dussart
 * @author Cosmin Baciu
 * @since 3.3
 */

@Service
public class ReliabilityServiceImpl implements ReliabilityService {

    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(ReliabilityServiceImpl.class);
    public static final String SUCCESS = "SUCCESS";

    @Autowired
    private UserMessageLogDefaultService userMessageLogService;

    @Autowired
    private BackendNotificationService backendNotificationService;

    @Autowired
    private MessageGroupDao messageGroupDao;

    @Autowired
    private UpdateRetryLoggingService updateRetryLoggingService;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    protected UserMessageService userMessageService;

    @Autowired
    protected SplitAndJoinService splitAndJoinService;

    @Autowired
    protected ResponseHandler responseHandler;

    @Autowired
    protected MessageRetentionDefaultService messageRetentionService;

    @Autowired
    protected NonRepudiationService nonRepudiationService;

    @Autowired
    protected SecurityProfileService securityProfileService;

    /**
     * {@inheritDoc}
     */
    private void handleDuplicateUserMessageRawEnvelope(UserMessage userMessage, ReliabilityDTO reliabilityDTO) {
        LOG.info("Updating the raw envelope for message [{}]", userMessage.getMessageId());
        try {
            // Update uses REQUIRES_NEW transaction to ensure the update is performed in a new transaction.
            // In case the update failed we prefer to keep the existing raw content and not roll back the entire exchange.
            nonRepudiationService.updateUserMessageRawEnvelopeInANewTransaction(reliabilityDTO.getRequestRawXMLMessage(), userMessage.getEntityId(), reliabilityDTO.isCompressed());
        } catch (Exception ex) {
            LOG.warn("Could not update the raw envelope for message entity id [{}].", userMessage.getEntityId(), ex);
        }
    }
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void handleReliability(ReliabilityDTO reliabilityDTO) {
        LOG.debug("Handling reliability");
        UserMessage userMessage = reliabilityDTO.getUserMessage();
        UserMessageLog userMessageLog = reliabilityDTO.getUserMessageLog();

        switch (reliabilityDTO.getReliabilityCheck()) {
            case OK:
                if (reliabilityDTO.getRequestRawXMLMessage() != null && reliabilityDTO.getRequestRawXMLMessage().length > 0) {
                    try {
                        // In rare cases, due to JMS delivery failures followed by redelivery, an ACK message is moved to WAITING_FOR_RETRY.
                        // A successful retry will find the saved UserMessageRawEnvelope, triggering a DataIntegrityViolationException.
                        // In this case, we don't want to fall into a failed exchange but rather update the UserMessageRawEnvelope and let the message be acknowledged.
                        nonRepudiationService.saveUserMessageRawEnvelopeInANewTransaction(reliabilityDTO.getRequestRawXMLMessage(), userMessage.getEntityId(), reliabilityDTO.isCompressed());
                    } catch (DataIntegrityViolationException e) {
                        handleDuplicateUserMessageRawEnvelope(userMessage, reliabilityDTO);
                    } catch (RuntimeException e) {
                        if (e.getClass().getName().contains("PersistenceException") || e.getClass().getName().contains("ConstraintViolationException")) {
                            handleDuplicateUserMessageRawEnvelope(userMessage, reliabilityDTO);
                        } else {
                            throw e;
                        }
                    }
                }
                responseHandler.saveResponse(reliabilityDTO.getResponseSoapMessage(), userMessage, reliabilityDTO.getResponseResult().getResponseMessaging());

                ResponseHandler.ResponseStatus responseStatus = reliabilityDTO.getResponseResult().getResponseStatus();
                switch (responseStatus) {
                    case OK:
                        userMessageLogService.setMessageAsAcknowledged(userMessage, userMessageLog);

                        if (userMessage.isMessageFragment()) {
                            String groupId = messageGroupDao.findGroupIdByUserMessageEntityId(userMessage.getEntityId());
                            splitAndJoinService.incrementSentFragments(groupId);
                        }
                        break;
                    case WARNING:
                        userMessageLogService.setMessageAsAckWithWarnings(userMessage, userMessageLog);
                        break;
                    default:
                        assert false;
                }

                backendNotificationService.notifyOfSendSuccess(userMessage, userMessageLog, userMessageLog.getAsyncNotificationOverride());

                userMessageLog.setSendAttempts(userMessageLog.getSendAttempts() + 1);
                messageRetentionService.deletePayloadOnSendSuccess(userMessage, userMessageLog);
                userMessageLogDao.update(userMessageLog);
                break;
            case WAITING_FOR_CALLBACK:
                updateRetryLoggingService.updateWaitingReceiptMessageRetryLogging(userMessage, reliabilityDTO.getLegConfiguration(), reliabilityDTO.getThrowable());
                break;
            case SEND_FAIL:
                updateRetryLoggingService.updatePushedMessageRetryLogging(userMessage, reliabilityDTO.getLegConfiguration(), reliabilityDTO.getAttempt(), reliabilityDTO.getThrowable());
                break;
            case ABORT:
                updateRetryLoggingService.messageFailedAndDeleteRawEnvelope(userMessage, userMessageLog);

                if (userMessage.isMessageFragment()) {
                    String groupId = messageGroupDao.findGroupIdByUserMessageEntityId(userMessage.getEntityId());
                    userMessageService.scheduleSplitAndJoinSendFailed(groupId, String.format("Message fragment [%s] has failed to be sent", userMessage.getMessageId()));
                }
                break;
        }

        LOG.debug("Finished handling reliability");
    }
}
