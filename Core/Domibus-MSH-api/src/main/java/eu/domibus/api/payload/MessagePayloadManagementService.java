package eu.domibus.api.payload;

/**
 * Service for managing message payloads and triggering message scheduling when complete.
 * Provides unified logic for payload storage, verification, and automatic scheduling.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public interface MessagePayloadManagementService {
    
    /**
     * Store payload and schedule message for sending if all payloads are ready.
     * This is the unified method for both upload and download flows.
     * 
     * Performs the following steps:
     * 1. Stores the payload content using PartInfoService
     * 2. Checks if all payloads for the message are ready
     * 3. Schedules the message for sending if applicable (only for CREATED status messages with autoSend=true)
     * 
     * @param messageEntityId the message entity ID
     * @param contentId the content ID (cid:xxx)
     * @param content the payload bytes
     * @param mimeType the MIME type
     * @param source description of source for logging (e.g., "manual upload", "download from URL")
     * @throws RuntimeException if storage fails
     */
    void storeAndScheduleIfReady(Long messageEntityId, String contentId, byte[] content, 
                                  String mimeType, String source);
}
