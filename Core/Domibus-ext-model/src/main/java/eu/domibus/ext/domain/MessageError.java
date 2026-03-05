package eu.domibus.ext.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * Represents a message error log entry for external services.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class MessageError implements Serializable {
    
    private static final long serialVersionUID = 1L;

    private Long id;
    private String errorCode;
    private String errorDetail;
    private Date timestamp;
    private Date notified;
    private String errorSignalMessageId;
    private String messageInErrorId;
    private String mshRole;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
    
    public String getErrorCode() {
        return errorCode;
    }
    
    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }
    
    public String getErrorDetail() {
        return errorDetail;
    }
    
    public void setErrorDetail(String errorDetail) {
        this.errorDetail = errorDetail;
    }
    
    public Date getTimestamp() {
        return timestamp;
    }
    
    public void setTimestamp(Date timestamp) {
        this.timestamp = timestamp;
    }
    
    public Date getNotified() {
        return notified;
    }
    
    public void setNotified(Date notified) {
        this.notified = notified;
    }

    public String getErrorSignalMessageId() {
        return errorSignalMessageId;
    }

    public void setErrorSignalMessageId(String errorSignalMessageId) {
        this.errorSignalMessageId = errorSignalMessageId;
    }

    public String getMessageInErrorId() {
        return messageInErrorId;
    }

    public void setMessageInErrorId(String messageInErrorId) {
        this.messageInErrorId = messageInErrorId;
    }

    public String getMshRole() {
        return mshRole;
    }

    public void setMshRole(String mshRole) {
        this.mshRole = mshRole;
    }
}
