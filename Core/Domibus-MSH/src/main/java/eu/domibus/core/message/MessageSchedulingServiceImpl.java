package eu.domibus.core.message;

import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.plugin.handler.MessageSubmitterHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessagingProcessingException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
 * @since 5.2.1
 */
@Service
public class MessageSchedulingServiceImpl implements MessageSchedulingService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSchedulingServiceImpl.class);

    private static final String PROPERTY_AUTO_SEND_IF_COMPLETE = "autoSendIfComplete";
    private static final String VALUE_TRUE = "true";

    private final PartInfoService partInfoService;

    private final UserMessageLogDefaultService userMessageLogService;

    private final MessageSubmitterHelper messageSubmitterHelper;

    public MessageSchedulingServiceImpl(PartInfoService partInfoService,
                                        UserMessageLogDefaultService userMessageLogService,
                                        MessageSubmitterHelper messageSubmitterHelper) {
        this.partInfoService = partInfoService;
        this.userMessageLogService = userMessageLogService;
        this.messageSubmitterHelper = messageSubmitterHelper;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void scheduleIfAutoSendEnabled(UserMessage userMessage) {
        Long messageEntityId = userMessage.getEntityId();
        if (isAutoSendEnabled(userMessage)) {
            LOG.info("[Scheduling] Auto-send is enabled. Triggering schedule check for message [{}]", messageEntityId);
            try {
                boolean scheduled = scheduleIfAllPayloadsReady(userMessage);
                if (scheduled) {
                    LOG.info("[Scheduling] Message auto-scheduled for sending: messageEntityId=[{}]", messageEntityId);
                } else {
                    LOG.debug("[Scheduling] Message not scheduled: messageEntityId=[{}] (payloads may still be missing or scheduling preconditions failed)", messageEntityId);
                }
            } catch (UserMessageException e) {
                LOG.warn("[Scheduling] Failed to schedule message: messageEntityId=[{}], error=[{}]",
                        messageEntityId, e.getMessage(), e);
                // Do not fail payload upload if scheduling fails.
                // Message content is already stored; this path does not perform retries.
                // Retrigger happens only if scheduling is invoked again (e.g. another upload attempt) or via explicit send flows.
                // For PMODE resolution failures (EbMS3Exception), submitScheduledMessage now validates PMODE before status transition,
                // so the message remains in CREATED.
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

        try {
            messageSubmitterHelper.submitScheduledMessage(userMessage, userMessageLog);

            LOG.info("[Scheduling] Scheduled message [{}]", userMessage.getMessageId());
            return true;
        } catch (EbMS3Exception e) {
            LOG.error("[Scheduling] Failed to schedule message [{}]: ebMS validation/configuration error", userMessage.getMessageId(), e);
            throw new UserMessageException("Failed to schedule message: " + e.getMessage(), e);
        } catch (DomibusCoreException e) {
            LOG.error("[Scheduling] Failed to schedule message [{}]: Domibus core error", userMessage.getMessageId(), e);
            throw new UserMessageException("Failed to schedule message: " + e.getMessage(), e);
        } catch (MessagingProcessingException e) {
            LOG.error("[Scheduling] Failed to schedule message [{}]: Messaging processing error", userMessage.getMessageId(), e);
            throw new UserMessageException("Failed to schedule message: " + e.getMessage(), e);
        }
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
