package eu.domibus.core.message;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.messaging.MessagingException;
import eu.domibus.api.model.*;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageDeleteService;
import eu.domibus.common.JPAConstants;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.acknowledge.MessageAcknowledgementDao;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.core.message.nonrepudiation.SignalMessageRawEnvelopeDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.MDCKey;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.apache.commons.lang3.StringUtils.isNotBlank;

/**
 * @author François Gautier
 * @since 5.1
 */
@Service
public class UserMessageDeleteServiceImpl implements UserMessageDeleteService {
    public static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageDefaultService.class);
    static final String MESSAGE = "Message [";

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private SignalMessageDao signalMessageDao;

    @Autowired
    private UserMessageLogDefaultService userMessageLogService;

    @Autowired
    private BackendNotificationService backendNotificationService;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private SignalMessageLogDao signalMessageLogDao;

    @Autowired
    private SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Autowired
    private ReceiptDao receiptDao;

    @Autowired
    private UserMessageRawEnvelopeDao userMessageRawEnvelopeDao;

    @Autowired
    private MessageAttemptDao messageAttemptDao;

    @Autowired
    private ErrorLogService errorLogService;

    @Autowired
    private MessageAcknowledgementDao messageAcknowledgementDao;

    @Autowired
    private UserMessageDao userMessageDao;


    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext(unitName = JPAConstants.PERSISTENCE_UNIT_NAME)
    protected EntityManager em;

    protected void addMessageIdToMDC(String messageId) {
        //add messageId to MDC map
        if (isNotBlank(messageId)) {
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
        }
    }

    @Transactional
    @Override
    public Runnable deleteFailedMessage(String messageId) {
        getFailedMessage(messageId);
        return deleteMessage(messageId, MSHRole.SENDING);
    }

    @Transactional
    @Override
    public Runnable deleteMessageNotInFinalStatus(String messageId, MSHRole mshRole) {
        UserMessageLog mes = getMessageNotInFinalStatus(messageId, mshRole);
        return deleteMessage(messageId, mes.getMshRole().getRole());
    }

    protected UserMessageLog getMessageNotInFinalStatus(String messageId, MSHRole mshRole) {
        UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId, mshRole);

        if (userMessageLog == null) {
            throw new MessageNotFoundException(messageId);
        }

        if (MessageStatus.getSuccessfulStates().contains(userMessageLog.getMessageStatus())) {
            throw new UserMessageException(DomibusCoreErrorCode.DOM_001, MESSAGE + messageId + "] is in final state [" + userMessageLog.getMessageStatus().name() + "]");
        }

        return userMessageLog;
    }

    @Transactional
    @Override
    public Runnable deleteMessageInFinalStatus(String messageId, MSHRole mshRole) {
        UserMessageLog mes = getMessageInFinalStatus(messageId, mshRole);
        return deleteMessage(messageId, mes.getMshRole().getRole());
    }

    protected UserMessageLog getMessageInFinalStatus(String messageId, MSHRole mshRole) {
        UserMessageLog userMessageLog = getNonDeletedUserMessageLog(messageId, mshRole);

        if (MessageStatus.getNotFinalStates().contains(userMessageLog.getMessageStatus())) {
            throw new UserMessageException(DomibusCoreErrorCode.DOM_001, MESSAGE + messageId + "] is not in final state [" + userMessageLog.getMessageStatus().name() + "]");
        }

        return userMessageLog;
    }

    protected UserMessageLog getNonDeletedUserMessageLog(String messageId, MSHRole mshRole) {
        UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId, mshRole);
        if (userMessageLog == null) {
            throw new MessageNotFoundException(messageId);
        }

        if (userMessageLog.getDeleted() != null) {
            throw new MessagingException(DomibusCoreErrorCode.DOM_007, MESSAGE + messageId + "] in state [" + userMessageLog.getMessageStatus().name() + "] is already deleted. Delete time: [" + userMessageLog.getDeleted() + "]", null);
        }

        return userMessageLog;
    }

    @Override
    @MDCKey({DomibusLogger.MDC_MESSAGE_ID, DomibusLogger.MDC_MESSAGE_ENTITY_ID, DomibusLogger.MDC_MESSAGE_ROLE})
    @Transactional(propagation = Propagation.REQUIRED)
    public Runnable deleteMessage(String messageId, MSHRole mshRole) {
        LOG.debug("Deleting message [{}]", messageId);

        //add messageId to MDC map
        addMessageIdToMDC(messageId);
        final UserMessageLog userMessageLog = userMessageLogDao.findByMessageIdSafely(messageId, mshRole);
        final SignalMessage signalMessage = signalMessageDao.findByUserMessageIdWithUserMessage(messageId, mshRole);
        final UserMessage userMessage = getUserMessage(messageId, signalMessage, userMessageLog);
        Runnable callback = notifyMessageDeletedAndClearPayload(userMessageLog, userMessage);
        if (MessageStatus.ACKNOWLEDGED != userMessageLog.getMessageStatus() &&
                MessageStatus.ACKNOWLEDGED_WITH_WARNING != userMessageLog.getMessageStatus()) {
            userMessageLogService.setMessageAsDeleted(userMessage, userMessageLog);
        }

        userMessageLogService.setSignalMessageAsDeleted(signalMessage);
        return callback;
    }

    protected UserMessage getUserMessage(String messageId, SignalMessage signalMessage, UserMessageLog userMessageLog) {
        final UserMessage userMessage;
        if (signalMessage == null) {
            LOG.debug("No signalMessage is present for [{}]", messageId);
            userMessage = userMessageLog.getUserMessage();
        } else {
            userMessage = signalMessage.getUserMessage();
        }
        return userMessage;
    }

    private Runnable notifyMessageDeletedAndClearPayload(UserMessageLog userMessageLog, UserMessage userMessage) {
        backendNotificationService.notifyMessageDeleted(userMessage, userMessageLog);

        userMessageLog.setDeleted(new Date());
        return partInfoService.clearPayloadData(userMessage.getEntityId());
    }

    protected UserMessageLog getFailedMessage(String messageId) {
        final UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId, MSHRole.SENDING); // is it always???
        if (userMessageLog == null) {
            throw new MessageNotFoundException(messageId, MSHRole.SENDING);
        }
        if (MessageStatus.SEND_FAILURE != userMessageLog.getMessageStatus()) {
            throw new UserMessageException(DomibusCoreErrorCode.DOM_001, MESSAGE + messageId + "] status is not [" + MessageStatus.SEND_FAILURE + "]");
        }
        return userMessageLog;
    }

    @Override
    public List<String> deleteMessagesInFinalStatusDuringPeriod(Long start, Long end, String originalUser) {
        final List<UserMessageLogDto> messagesToDelete = userMessageLogDao.findMessagesToDeleteInFinalStatus(originalUser, start, end);
        if (CollectionUtils.isEmpty(messagesToDelete)) {
            LOG.debug("Cannot find messages to delete in final status [{}] using start ID_PK date-hour [{}], end ID_PK date-hour [{}] and final recipient [{}]", messagesToDelete, start, end, originalUser);
            return Collections.emptyList();
        }
        LOG.debug("Found messages to delete in final status [{}] using start ID_PK date-hour [{}], end ID_PK date-hour [{}] and final recipient [{}]", messagesToDelete, start, end, originalUser);
        final List<String> deletedMessages = new ArrayList<>();
        for (UserMessageLogDto uml : messagesToDelete) {
            new TransactionTemplate(transactionManager).execute(status -> {
                Runnable callback = () -> {
                };
                try {
                    final UserMessageLog userMessageLog = userMessageLogDao.findByMessageIdSafely(uml.getMessageId(), uml.getMshRole());
                    callback = findAndSetFinalStatusMessageAsDeleted(userMessageLog);
                    deletedMessages.add(uml.getMessageId());
                } catch (Exception e) {
                    LOG.error("Failed to delete message [{}]", uml.getMessageId(), e);
                }

                return callback;
            }).run();
        }

        LOG.debug("Deleted messages in final status [{}] using start ID_PK date-hour [{}], end ID_PK date-hour [{}] and final recipient [{}]", deletedMessages, start, end, originalUser);

        return deletedMessages;
    }

    protected Runnable findAndSetFinalStatusMessageAsDeleted(UserMessageLog userMessageLog) {
        String messageId = userMessageLog.getUserMessage().getMessageId();
        MSHRole mshRole = userMessageLog.getUserMessage().getMshRole().getRole();
        LOG.debug("Deleting message in final status [{}]", messageId);
        addMessageIdToMDC(messageId);

        final SignalMessage signalMessage = signalMessageDao.findByUserMessageIdWithUserMessage(messageId, mshRole);
        final UserMessage userMessage = getUserMessage(messageId, signalMessage, userMessageLog);
        Runnable callback = notifyMessageDeletedAndClearPayload(userMessageLog, userMessage);
        userMessageLogService.setMessageAsDeleted(userMessage, userMessageLog);
        userMessageLogService.setSignalMessageAsDeleted(signalMessage);

        return callback;
    }


    @Override
    @Transactional
    public void deleteMessagesWithIDs(List<Long> ids) {

        LOG.debug("Deleting [{}] user messages", ids.size());
        LOG.trace("Deleting user messages [{}]", ids);

        List<String> filenames = partInfoService.findFileSystemPayloadFilenames(ids);
        partInfoService.deletePayloadFiles(filenames);

        em.flush();
        int deleteResult = userMessageLogDao.deleteMessageLogs(ids);
        logDeleted("Deleted [{}] userMessageLogs.", deleteResult);
        deleteResult = signalMessageLogDao.deleteMessageLogs(ids);
        logDeleted("Deleted [{}] signalMessageLogs.", deleteResult);
        deleteResult = signalMessageRawEnvelopeDao.deleteMessages(ids);
        logDeleted("Deleted [{}] signalMessageRaws.", deleteResult);
        deleteResult = receiptDao.deleteReceipts(ids);
        logDeleted("Deleted [{}] receipts.", deleteResult);
        deleteResult = signalMessageDao.deleteMessages(ids);
        logDeleted("Deleted [{}] signalMessages.", deleteResult);
        deleteResult = userMessageRawEnvelopeDao.deleteMessages(ids);
        logDeleted("Deleted [{}] userMessageRaws.", deleteResult);
        deleteResult = messageAttemptDao.deleteAttemptsByMessageIds(ids);
        logDeleted("Deleted [{}] attempts.", deleteResult);

        deleteResult = errorLogService.deleteErrorLogsByMessageIdInError(ids);
        logDeleted("Deleted [{}] deleteErrorLogsByMessageIdInError.", deleteResult);
        deleteResult = messageAcknowledgementDao.deleteMessageAcknowledgementsByMessageIds(ids);
        logDeleted("Deleted [{}] deleteMessageAcknowledgementsByMessageIds.", deleteResult);

        deleteResult = userMessageDao.deleteMessages(ids);
        logDeleted("Deleted [{}] userMessages.", deleteResult);
    }

    private void logDeleted(String message, int deletedNr) {
        if (deletedNr > 0) {
            LOG.info(message, deletedNr);
        }
    }
}
