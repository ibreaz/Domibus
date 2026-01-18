package eu.domibus.api.payload;

/**
 * Service for asynchronously downloading payload content from external sources (file:// or http://).
 * This service allows plugins to initiate payload downloads without blocking the submission flow.
 * Download progress and completion are reported via PayloadProcessedEvent notifications.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public interface AsyncPayloadDownloadService {

    /**
     * Schedules an asynchronous download of payload content from a URL.
     * The download will be executed in a background thread and the result
     * will be stored using PayloadExtService.
     * Plugins will be notified via PayloadProcessedEvent upon completion.
     *
     * @param messageId the AS4 message ID (for event notifications)
     * @param contentId the attachment content ID (for event notifications)
     * @param messageEntityId the message entity ID
     * @param attachmentEntityId the attachment entity ID
     * @param sourceUrl the URL to download from (file:// or http://)
     * @param contentType the expected content type
     * @param asyncNotif whether to send async notifications (from leg configuration)
     */
    void scheduleDownload(String messageId, String contentId,
                          Long messageEntityId, Long attachmentEntityId,
                          String sourceUrl, String contentType, boolean asyncNotif);
}
