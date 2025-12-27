package eu.domibus.core.message;

import eu.domibus.api.message.MessageSchedulingService;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.jms.DispatchMessageCreator;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.jms.spi.InternalJMSConstants;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.jms.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

@Service
public class MessageSchedulingServiceImpl implements MessageSchedulingService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSchedulingServiceImpl.class);

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private UserMessageLogDefaultService userMessageLogService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    @Lazy
    private PModeProvider pModeProvider;

    @Autowired
    private PullMessageService pullMessageService;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    @Qualifier(InternalJMSConstants.SEND_MESSAGE_QUEUE)
    private Queue sendMessageQueue;

    @Autowired
    @Qualifier(InternalJMSConstants.SEND_LARGE_MESSAGE_QUEUE)
    private Queue sendLargeMessageQueue;

    @Autowired
    protected UserMessagePriorityService userMessagePriorityService;

    @Autowired
    private UserMessageServiceHelper userMessageServiceHelper;

    @Transactional
    public boolean scheduleIfAllPayloadsReady(Long messageEntityId) {
        LOG.info("[Scheduling] Checking if all payloads ready for message [{}]", messageEntityId);

        if (!partInfoService.areAllPayloadsUploaded(messageEntityId)) {
            LOG.info("[Scheduling] Not all payloads ready for message [{}], skipping", messageEntityId);
            return false;
        }

        UserMessageLog userMessageLog = userMessageLogService.findByEntityId(messageEntityId);
        if (userMessageLog == null) {
            LOG.warn("[Scheduling] UserMessageLog not found for message [{}]", messageEntityId);
            return false;
        }

        MessageStatus currentStatus = userMessageLog.getMessageStatus();
        if (currentStatus != MessageStatus.CREATED) {
            LOG.debug("[Scheduling] Message [{}] not in CREATED (current: [{}]), skipping", messageEntityId, currentStatus);
            return false;
        }

        UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        if (userMessage == null) {
            LOG.warn("[Scheduling] UserMessage not found for message [{}]", messageEntityId);
            return false;
        }

        // Pure executor: if this method is called, the caller has already decided to send
        // Policy checks (autoSend) are done by MessagePayloadManagementService

        ProcessingType processingType = userMessageLog.getProcessingType();

        try {
            MessageStatus targetStatus = (processingType == ProcessingType.PULL)
                    ? MessageStatus.READY_TO_PULL
                    : MessageStatus.SEND_ENQUEUED;

            LOG.info("[Scheduling] Transitioning message [{}] from CREATED to [{}]", userMessage.getMessageId(), targetStatus);

            userMessageLogService.updateUserMessageStatus(userMessage, userMessageLog, targetStatus);

            MessageExchangeConfiguration exchangeConfig = pModeProvider.findUserMessageExchangeContext(
                    userMessage, MSHRole.SENDING, processingType);
            LegConfiguration legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());

            if (MessageStatus.READY_TO_PULL != targetStatus) {
                sendToDispatchQueue(userMessage, userMessageLog);
            } else {
                LOG.debug("[Scheduling] Message:[{}] add pull message lock", userMessage.getMessageId());
                pullMessageService.addPullMessageLock(userMessage, userMessage.getPartyInfo().getToParty(), legConfiguration, userMessageLog);
            }

            LOG.info("[Scheduling] Scheduled message [{}] (status: [{}])", userMessage.getMessageId(), targetStatus);
            return true;
        } catch (EbMS3Exception e) {
            LOG.error("[Scheduling] Failed to schedule message [{}]: PMode configuration error", userMessage.getMessageId(), e);
            return false;
        } catch (Exception e) {
            LOG.error("[Scheduling] Failed to schedule message [{}]", userMessage.getMessageId(), e);
            throw new RuntimeException("Failed to schedule message: " + e.getMessage(), e);
        }
    }
    protected void sendToDispatchQueue(final UserMessage userMessage, final UserMessageLog userMessageLog) {
        final JmsMessage jmsMessage = new DispatchMessageCreator(userMessage.getMessageId(), userMessage.getEntityId()).createMessage();
        if (userMessage.isSplitAndJoin()) {
            LOG.debug("[Scheduling] Sending message to sendLargeMessageQueue");
            jmsMessage.setPriority(getPriority(userMessage));
            jmsManager.sendMessageToQueue(jmsMessage, sendLargeMessageQueue);
        } else {
            jmsMessage.setPriority(getPriority(userMessage));
            LOG.debug("[Scheduling] Sending message to sendMessageQueue");
            jmsManager.sendMessageToQueue(jmsMessage, sendMessageQueue);
        }

        userMessageLog.setScheduled(new Date());
        userMessageLogService.update(userMessageLog);
    }

    protected int getPriority(UserMessage userMessage) {
        String service = userMessageServiceHelper.getService(userMessage);
        String action = userMessageServiceHelper.getAction(userMessage);
        Integer priority = userMessagePriorityService.getPriority(service, action);
        return priority == null ? 4 : priority;
    }
}
