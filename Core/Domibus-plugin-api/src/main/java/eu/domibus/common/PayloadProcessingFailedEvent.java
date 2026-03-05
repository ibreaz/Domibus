package eu.domibus.common;

/**
 * Event fired when payload processing (upload or download) fails.
 * This event provides explicit error information with strong typing,
 * avoiding the need for "magic strings" in event properties.
 * 
 * <p>This event is fired in the following scenarios:</p>
 * <ul>
 *   <li>Upload failure: when backend plugin fails to upload attachment content (payloadType=MANUAL_UPLOAD)</li>
 *   <li>Download failure: when Domibus fails to download content from HTTP/file reference (payloadType=FILE_REFERENCE)</li>
 * </ul>
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class PayloadProcessingFailedEvent extends PayloadAbstractEvent {

    private String errorMessage;
    private PayloadType payloadType;

    /**
     * Default constructor for Jackson deserialization.
     */
    public PayloadProcessingFailedEvent() {
    }

    /**
     * Creates a payload processing failed event.
     * 
     * @param messageId the AS4 message ID
     * @param cid the content ID of the failed attachment
     * @param errorMessage detailed error message describing the failure
     * @param payloadType the type of payload operation that failed (MANUAL_UPLOAD or FILE_REFERENCE)
     */
    public PayloadProcessingFailedEvent(String messageId, String cid, String errorMessage, PayloadType payloadType) {
        this.messageId = messageId;
        this.cid = cid;
        this.errorMessage = errorMessage;
        this.payloadType = payloadType;
    }

    /**
     * Gets the error message describing the failure.
     * @return the error message
     */
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * Sets the error message (for Jackson deserialization).
     * @param errorMessage the error message
     */
    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    /**
     * Gets the payload type that failed.
     * @return the payload type (MANUAL_UPLOAD for upload failure, FILE_REFERENCE for download failure)
     */
    public PayloadType getPayloadType() {
        return payloadType;
    }

    /**
     * Sets the payload type (for Jackson deserialization).
     * @param payloadType the payload type
     */
    public void setPayloadType(PayloadType payloadType) {
        this.payloadType = payloadType;
    }

    @Override
    public String toString() {
        return "PayloadProcessingFailedEvent{" +
                "messageId='" + messageId + '\'' +
                ", cid='" + cid + '\'' +
                ", errorMessage='" + errorMessage + '\'' +
                ", payloadType=" + payloadType +
                '}';
    }
}
