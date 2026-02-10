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

/**
 * Service implementation for scheduling messages.
 * <p>
 * This class is responsible for checking if a message is ready to be scheduled and performing the transition
 * to the sending queue (for push) or ready status (for pull).
 * <p>
 * It was introduced to handle scenarios where message scheduling must be deferred until specific conditions are met,
 * such as ensuring all payloads are fully uploaded when the "autoSendIfComplete" feature is used.
 * This separation allows for asynchronous payload uploads and ensures that messages are only dispatched
 * when all their parts are available and validated.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class MessageSchedulingServiceImpl implements MessageSchedulingService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSchedulingServiceImpl.class);

    private static final String PROPERTY_AUTO_SEND_IF_COMPLETE = "autoSendIfComplete";
    private static final String VALUE_TRUE = "true";

    private final PartInfoService partInfoService;

    private final UserMessageLogDefaultService userMessageLogService;

    private final PModeProvider pModeProvider;

    private final PullMessageService pullMessageService;

    private final JMSManager jmsManager;

    private final Queue sendMessageQueue;

    private final Queue sendLargeMessageQueue;

    protected final UserMessagePriorityService userMessagePriorityService;

    private final UserMessageServiceHelper userMessageServiceHelper;

    public MessageSchedulingServiceImpl(PartInfoService partInfoService,
                                        UserMessageLogDefaultService userMessageLogService,
                                        @Lazy PModeProvider pModeProvider,
                                        PullMessageService pullMessageService,
                                        JMSManager jmsManager,
                                        @Qualifier(InternalJMSConstants.SEND_MESSAGE_QUEUE) Queue sendMessageQueue,
                                        @Qualifier(InternalJMSConstants.SEND_LARGE_MESSAGE_QUEUE) Queue sendLargeMessageQueue,
                                        UserMessagePriorityService userMessagePriorityService,
                                        UserMessageServiceHelper userMessageServiceHelper) {
        this.partInfoService = partInfoService;
        this.userMessageLogService = userMessageLogService;
        this.pModeProvider = pModeProvider;
        this.pullMessageService = pullMessageService;
        this.jmsManager = jmsManager;
        this.sendMessageQueue = sendMessageQueue;
        this.sendLargeMessageQueue = sendLargeMessageQueue;
        this.userMessagePriorityService = userMessagePriorityService;
        this.userMessageServiceHelper = userMessageServiceHelper;
    }

    @Override
    public void scheduleIfAutoSendEnabled(UserMessage userMessage) {
        Long messageEntityId = userMessage.getEntityId();
        if (isAutoSendEnabled(userMessage)) {
            LOG.info("[Scheduling] Auto-send is enabled. Triggering schedule check for message [{}]", messageEntityId);
            try {
                boolean scheduled = scheduleIfAllPayloadsReady(userMessage);
                if (scheduled) {
                    LOG.info("[Scheduling] Message auto-scheduled for sending: messageEntityId=[{}]", messageEntityId);
                } else {
                    LOG.debug("[Scheduling] Message not scheduled yet (some payloads still missing): messageEntityId=[{}]", messageEntityId);
                }
            } catch (Exception e) {
                LOG.warn("[Scheduling] Failed to schedule message: messageEntityId=[{}], error=[{}]",
                        messageEntityId, e.getMessage(), e);
                // Don't throw - payload storage succeeded, scheduling failure is non-critical
            }
        } else {
            LOG.debug("[Scheduling] Auto-send is disabled for message [{}].", messageEntityId);
        }
    }

    @Override
    @Transactional
    public boolean scheduleIfAllPayloadsReady(UserMessage userMessage) {
        Long messageEntityId = userMessage.getEntityId();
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

    /**
     * Checks if autoSendIfComplete is enabled for the message by reading the message property.
     * If the property is not set or set to false, automatic sending is disabled.
     *
     * @param userMessage the message to check
     * @return true if autoSendIfComplete property is set to "true", false otherwise
     */
    private boolean isAutoSendEnabled(UserMessage userMessage) {
        if (userMessage == null || userMessage.getMessageProperties() == null) {
            return false;
        }
        return userMessage.getMessageProperties().stream()
                .anyMatch(p -> PROPERTY_AUTO_SEND_IF_COMPLETE.equalsIgnoreCase(p.getName())
                        && VALUE_TRUE.equalsIgnoreCase(p.getValue()));
    }
}
