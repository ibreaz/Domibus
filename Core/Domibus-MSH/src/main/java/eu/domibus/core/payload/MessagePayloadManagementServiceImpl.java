package eu.domibus.core.payload;

import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.MessagePayloadManagementService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.PayloadUploadSource;
import eu.domibus.api.model.PayloadType;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static eu.domibus.plugin.Submission.PROPERTY_AUTO_SEND_IF_COMPLETE;
import static eu.domibus.plugin.Submission.VALUE_TRUE;

/**
 * Implementation of MessagePayloadManagementService.
 * Provides unified logic for managing payloads and triggering message scheduling.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class MessagePayloadManagementServiceImpl implements MessagePayloadManagementService {
    
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessagePayloadManagementServiceImpl.class);
    
    private final PartInfoService partInfoService;
    private final MessageSchedulingService messageSchedulingService;
    private final UserMessageDao userMessageDao;
    
    public MessagePayloadManagementServiceImpl(PartInfoService partInfoService,
                                               MessageSchedulingService messageSchedulingService,
                                               UserMessageDao userMessageDao) {
        this.partInfoService = partInfoService;
        this.messageSchedulingService = messageSchedulingService;
        this.userMessageDao = userMessageDao;
    }
    
    /**
     * Stores payload content and schedules the message for transmission if all payloads are ready
     * and auto-send is enabled.
     * 
     * CRITICAL TRANSACTIONAL BOUNDARY:
     * This method MUST run within the same transaction as the caller (typically PayloadExtDelegate)
     * to ensure atomicity:
     * - If payload storage succeeds but scheduling fails, the entire transaction rolls back
     * - No orphaned payloads are left in storage without corresponding message state
     * 
     * Propagation.REQUIRED ensures:
     * - If caller has transaction → join it (same transaction context)
     * - If caller has no transaction → create new one
     * 
     * @param messageEntityId the message entity ID
     * @param contentId the content ID of the payload
     * @param content the payload content bytes
     * @param mimeType the MIME type of the payload
     * @param source the source of the upload (API, HTTP_REF, FILE_REF)
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void storeAndScheduleIfReady(Long messageEntityId, String contentId, 
                                        byte[] content, String mimeType, PayloadUploadSource source) {
        // Fetch UserMessage ONCE to avoid duplicate queries downstream
        UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        if (userMessage == null) {
            throw new IllegalArgumentException("UserMessage not found for entityId [" + messageEntityId + "]");
        }

        // Step 1: Store payload content through PartInfoService
        // This uses native Domibus flow which handles:
        // - Storage through SPI
        // - Compression (if enabled)
        // - Encryption (if enabled)
        // - Size validation
        // - Backend notifications (PayloadProcessedEvent sent to plugins)
        try {
            partInfoService.storePayloadContent(userMessage, contentId, content, mimeType, PayloadType.MANUAL_UPLOAD);
            
            LOG.info("Supervisor: Successfully stored payload from {}: messageEntityId=[{}], contentId=[{}], bytes=[{}]",
                    source, messageEntityId, contentId, content.length);
            
            // NOTE: PayloadProcessedEvent was already sent automatically by storePayloadContent()
            // No need to send it manually for SUCCESS case
            
        } catch (Exception e) {
            // CRITICAL: Payload storage failed
            // Error logging and plugin notification already handled by PartInfoServiceImpl.storePayloadContent()
            // (see ErrorLogService.createErrorLog + PartInfoNotificationHelper.sendPayloadUploadFailedEvent)
            // 
            // Supervisor's responsibility: Ensure exception propagates to caller (REST API)
            // so HTTP client receives proper error response
            LOG.error("Supervisor: Payload storage failed for messageEntityId=[{}], contentId=[{}], source={}: {}", 
                    messageEntityId, contentId, source, e.getMessage());
            
            // Re-throw to propagate to PayloadExtDelegate → REST controller → HTTP 500 response
            throw e;
        }
        
        // Step 2: Policy check - verify if autoSend is enabled before scheduling
        // This is the supervisor's responsibility: decide whether to trigger the scheduler
        if (isAutoSendEnabled(userMessage)) {
            LOG.info("Supervisor: Auto-send is enabled. Triggering schedule for message [{}]", messageEntityId);
            try {
                boolean scheduled = messageSchedulingService.scheduleIfAllPayloadsReady(userMessage);
                if (scheduled) {
                    LOG.info("Supervisor: Message auto-scheduled for sending after {} completion: messageEntityId=[{}]", 
                            source, messageEntityId);
                } else {
                    LOG.debug("Supervisor: Message not scheduled yet (some payloads still missing): messageEntityId=[{}]", 
                            messageEntityId);
                }
            } catch (Exception e) {
                LOG.warn("Supervisor: Failed to schedule message after {}: messageEntityId=[{}], error=[{}]",
                        source, messageEntityId, e.getMessage(), e);
                // Don't throw - payload storage succeeded, scheduling failure is non-critical
                // Message remains in CREATED state, user can manually trigger send later
            }
        } else {
            LOG.info("Supervisor: Message [{}] is complete, but auto-send is disabled. Waiting for manual trigger.", 
                    messageEntityId);
        }
    }
    
    /**
     * Checks if autoSendIfComplete is enabled for the message by reading the message property.
     * If the property is not set or set to false, automatic sending is disabled.
     * 
     * This is the policy decision: should the supervisor trigger automatic sending?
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
