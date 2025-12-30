package eu.domibus.common;

/**
 * Event fired when payload processing (upload or download) fails.
 * This event provides explicit error information with strong typing,
 * avoiding the need for "magic strings" in event properties.
 * 
 * <p>This event is fired in the following scenarios:</p>
 * <ul>
 *   <li>Upload failure: when backend plugin fails to upload attachment content</li>
 *   <li>Download failure: when Domibus fails to download content from HTTP/file reference</li>
 * </ul>
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public class PayloadProcessingFailedEvent extends PayloadAbstractEvent {

    private final String errorMessage;
    private final boolean upload;

    /**
     * Creates a payload processing failed event.
     * 
     * @param messageId the AS4 message ID
     * @param cid the content ID of the failed attachment
     * @param errorMessage detailed error message describing the failure
     * @param upload true if this was an upload failure, false for download failure
     */
    public PayloadProcessingFailedEvent(String messageId, String cid, String errorMessage, boolean upload) {
        this.messageId = messageId;
        this.cid = cid;
        this.errorMessage = errorMessage;
        this.upload = upload;
    }

    /**
     * Gets the error message describing the failure.
     * @return the error message
     */
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * Checks if this was an upload failure.
     * @return true if upload failed, false if download failed
     */
    public boolean isUpload() {
        return upload;
    }

    /**
     * Checks if this was a download failure.
     * @return true if download failed, false if upload failed
     */
    public boolean isDownload() {
        return !upload;
    }

    @Override
    public String toString() {
        return "PayloadProcessingFailedEvent{" +
                "messageId='" + messageId + '\'' +
                ", cid='" + cid + '\'' +
                ", errorMessage='" + errorMessage + '\'' +
                ", type=" + (upload ? "UPLOAD" : "DOWNLOAD") +
                '}';
    }
}
