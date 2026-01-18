package eu.domibus.core.message;

import eu.domibus.api.model.UserMessage;
import eu.domibus.common.PayloadType;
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
 * @author GitHub Copilot
 * @since 5.2
 */
@Service
public class PartInfoNotificationHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfoNotificationHelper.class);

    protected final BackendNotificationService backendNotificationService;

    public PartInfoNotificationHelper(BackendNotificationService backendNotificationService) {
        this.backendNotificationService = backendNotificationService;
    }

    /**
     * Send notification event for upload failure using independent transaction.
     * This method uses REQUIRES_NEW to ensure the event is committed even if parent transaction rolls back.
     *
     * @param userMessage  The user message
     * @param contentId    The content ID of the failed payload
     * @param backendName  The backend name
     * @param errorMessage The error message
     * @param asyncNotif   Whether to send async notifications (from leg configuration)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sendPayloadUploadFailedEvent(UserMessage userMessage, String contentId,
                                             String backendName, String errorMessage, boolean asyncNotif) {
        LOG.debug("Sending PayloadProcessingFailedEvent for upload failure: messageId=[{}], contentId=[{}], error=[{}]",
                userMessage.getMessageId(), contentId, errorMessage);

        try {
            // Send new PayloadProcessingFailedEvent with MANUAL_UPLOAD type
            backendNotificationService.notifyPayloadProcessingFailed(userMessage, contentId, errorMessage, eu.domibus.api.model.PayloadType.MANUAL_UPLOAD, backendName, asyncNotif);

            LOG.info("PayloadProcessingFailedEvent sent successfully for upload failure: messageId=[{}], contentId=[{}]",
                    userMessage.getMessageId(), contentId);
        } catch (Exception e) {
            LOG.error("Failed to send PayloadProcessingFailedEvent for upload failure: messageId=[{}], contentId=[{}]",
                    userMessage.getMessageId(), contentId, e);
            // Don't re-throw - this is a best-effort notification
        }
    }
}
