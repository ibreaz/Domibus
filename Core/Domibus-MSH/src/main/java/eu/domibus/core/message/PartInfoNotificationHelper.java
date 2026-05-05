package eu.domibus.core.message;

import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Helper service for sending payload notifications with independent transactions.
 * Extracted from PartInfoServiceImpl to avoid AopContext.currentProxy() usage.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class PartInfoNotificationHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfoNotificationHelper.class);

    protected final BackendNotificationService backendNotificationService;

    public PartInfoNotificationHelper(BackendNotificationService backendNotificationService) {
        this.backendNotificationService = backendNotificationService;
    }

    /**
     * Send a notification event for payload processing failure using an independent transaction.
     * This method uses REQUIRES_NEW to ensure the event is committed even if the parent transaction rolls back.
     *
     * @param userMessage the user message
     * @param contentId the content ID of the failed payload
     * @param payloadType the payload type that failed processing
     * @param backendName the backend name
     * @param errorMessage the error message
     * @param asyncNotif whether to send async notifications from the leg configuration
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sendPayloadProcessingFailedEvent(UserMessage userMessage,
                                                 String contentId,
                                                 PayloadType payloadType,
                                                 String backendName,
                                                 String errorMessage,
                                                 boolean asyncNotif) {
        LOG.debug("Sending PayloadProcessingFailedEvent for payloadType=[{}] failure: messageId=[{}], contentId=[{}], error=[{}]",
                payloadType, userMessage.getMessageId(), contentId, errorMessage);

        try {
            backendNotificationService.notifyPayloadProcessingFailed(userMessage, contentId, errorMessage, payloadType, backendName, asyncNotif);

            LOG.info("PayloadProcessingFailedEvent sent successfully for payloadType=[{}] failure: messageId=[{}], contentId=[{}]",
                    payloadType, userMessage.getMessageId(), contentId);
        } catch (Exception e) {
            LOG.error("Failed to send PayloadProcessingFailedEvent for payloadType=[{}] failure: messageId=[{}], contentId=[{}]",
                    payloadType, userMessage.getMessageId(), contentId, e);
            // Don't re-throw - this is a best-effort notification
        }
    }
}
