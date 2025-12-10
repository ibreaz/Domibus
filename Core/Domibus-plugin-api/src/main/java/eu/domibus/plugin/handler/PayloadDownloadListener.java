package eu.domibus.plugin.handler;

/**
 * SPI (Service Provider Interface) for listening to payload download events.
 * Plugins can implement this interface to be notified when payload downloads
 * from external references (file://, http://, https://) start, progress, or complete.
 * 
 * <p>This allows plugins to maintain their own detailed tracking (e.g., REST plugin's
 * REST_PLUGIN_TB_ATTACHMENT table with status DOWNLOADING, AVAILABLE, DOWNLOAD_FAILED)
 * while the core handles the actual download logic.</p>
 * 
 * <p>All implementations are automatically discovered by Spring via component scanning.</p>
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public interface PayloadDownloadListener {

    /**
     * Called when a payload download is about to start.
     * 
     * @param messageId the AS4 message ID
     * @param contentId the attachment content ID (cid)
     */
    void onDownloadStarted(String messageId, String contentId);

    /**
     * Called periodically during download to report progress.
     * 
     * @param messageId the AS4 message ID
     * @param contentId the attachment content ID (cid)
     * @param bytesDownloaded number of bytes downloaded so far
     */
    void onDownloadProgress(String messageId, String contentId, long bytesDownloaded);

    /**
     * Called when a payload download completes (successfully or with error).
     * 
     * @param messageId the AS4 message ID
     * @param contentId the attachment content ID (cid)
     * @param success true if download succeeded, false if failed
     * @param errorMessage error details if success=false, null otherwise
     */
    void onDownloadCompleted(String messageId, String contentId, boolean success, String errorMessage);
}
