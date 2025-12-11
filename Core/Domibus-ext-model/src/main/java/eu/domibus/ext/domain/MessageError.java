package eu.domibus.ext.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * Represents a message error log entry for external services.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public class MessageError implements Serializable {
    
    private static final long serialVersionUID = 1L;
    
    private String errorCode;
    private String errorDetail;
    private Date timestamp;
    private Date notified;
    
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
}
