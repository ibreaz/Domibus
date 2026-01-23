package eu.domibus.ext.domain;

import java.io.Serializable;

/**
 * Represents message attachment metadata for external services.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public class Attachment implements Serializable {
    
    private static final long serialVersionUID = 1L;
    
    private String contentId;
    private String mimeType;
    private String description;
    private boolean inBody;
    private Long size; // Size in bytes, null if unknown
    private String contentStatus; // AVAILABLE, MISSING, or plugin-specific values like EXCLUDED
    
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
    
    public String getContentStatus() {
        return contentStatus;
    }
    
    public void setContentStatus(String contentStatus) {
        this.contentStatus = contentStatus;
    }
}
