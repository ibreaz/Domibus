package eu.domibus.ext.domain;

import java.io.Serializable;

/**
 * Represents message attachment metadata for external services.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class AttachmentDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String contentId;
    private String mimeType;
    private String description;
    private boolean inBody;
    private Long size; // Size in bytes, null if unknown
    private AttachmentContentStatusDTO contentStatus;
    private PayloadTypeDTO type;
    private PayloadProcessingStateDTO processingState;
    private String processingDetail;

    public String getContentId() {
        return contentId;
    }

    public void setContentId(String contentId) {
        this.contentId = contentId;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isInBody() {
        return inBody;
    }

    public void setInBody(boolean inBody) {
        this.inBody = inBody;
    }

    public Long getSize() {
        return size;
    }

    public void setSize(Long size) {
        this.size = size;
    }

    public AttachmentContentStatusDTO getContentStatus() {
        return contentStatus;
    }

    public void setContentStatus(AttachmentContentStatusDTO contentStatus) {
        this.contentStatus = contentStatus;
    }

    public PayloadTypeDTO getType() {
        return type;
    }

    public void setType(PayloadTypeDTO type) {
        this.type = type;
    }

    public PayloadProcessingStateDTO getProcessingState() {
        return processingState;
    }

    public void setProcessingState(PayloadProcessingStateDTO processingState) {
        this.processingState = processingState;
    }

    public String getProcessingDetail() {
        return processingDetail;
    }

    public void setProcessingDetail(String processingDetail) {
        this.processingDetail = processingDetail;
    }

    /**
     * @deprecated use {@link #getType()}.
     */
    @Deprecated
    public PayloadTypeDTO getPayloadType() {
        return getType();
    }

    /**
     * @deprecated use {@link #setType(PayloadTypeDTO)}.
     */
    @Deprecated
    public void setPayloadType(PayloadTypeDTO payloadType) {
        setType(payloadType);
    }

    /**
     * @deprecated use {@link #getProcessingState()}.
     */
    @Deprecated
    public PayloadProcessingStateDTO getPayloadProcessingState() {
        return getProcessingState();
    }

    /**
     * @deprecated use {@link #setProcessingState(PayloadProcessingStateDTO)}.
     */
    @Deprecated
    public void setPayloadProcessingState(PayloadProcessingStateDTO payloadProcessingState) {
        setProcessingState(payloadProcessingState);
    }

    /**
     * @deprecated use {@link #getProcessingDetail()}.
     */
    @Deprecated
    public String getPayloadProcessingDetail() {
        return getProcessingDetail();
    }

    /**
     * @deprecated use {@link #setProcessingDetail(String)}.
     */
    @Deprecated
    public void setPayloadProcessingDetail(String payloadProcessingDetail) {
        setProcessingDetail(payloadProcessingDetail);
    }
}