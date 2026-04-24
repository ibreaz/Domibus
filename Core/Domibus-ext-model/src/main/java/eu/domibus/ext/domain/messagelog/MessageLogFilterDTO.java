package eu.domibus.ext.domain.messagelog;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * DTO for filtering message logs from plugins.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class MessageLogFilterDTO implements Serializable {

    private int limit = 10;
    private Boolean asc = true;
    private String orderBy;

    private String messageId;
    private String conversationId;
    private String mshRole;
    private String messageType = "USER_MESSAGE";
    private String processingType;
    private String messageStatus;
    private List<String> messageStatuses;
    private String notificationStatus;

    private String fromPartyId;
    private String toPartyId;
    private String refToMessageId;
    private String originalSender;
    private String finalRecipient;

    private Date receivedFrom;
    private Date receivedTo;

    private Boolean testMessage;
    private String action;
    private String serviceType;
    private String serviceValue;

    private List<String> fields;
    /**
     * Entity ID-based cursor for forward pagination.
        * Messages with entityId > cursorAfterEntityId will be returned.
     * This is preferred over String cursor as entityId is monotonic (TSID).
     */
        private Long cursorAfterEntityId;
    /**
     * Entity ID-based cursor for backward pagination.
     * Messages with entityId < cursorBeforeEntityId will be returned.
     * Used for navigating to previous pages.
     */
    private Long cursorBeforeEntityId;

    public int getLimit() {
        return limit;
    }

    public void setLimit(int limit) {
        this.limit = limit;
    }

    public Boolean getAsc() {
        return asc;
    }

    public void setAsc(Boolean asc) {
        this.asc = asc;
    }

    public String getOrderBy() {
        return orderBy;
    }

    public void setOrderBy(String orderBy) {
        this.orderBy = orderBy;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public String getMshRole() {
        return mshRole;
    }

    public void setMshRole(String mshRole) {
        this.mshRole = mshRole;
    }

    public String getMessageType() {
        return messageType;
    }

    public void setMessageType(String messageType) {
        this.messageType = messageType;
    }

    public String getProcessingType() {
        return processingType;
    }

    public void setProcessingType(String processingType) {
        this.processingType = processingType;
    }

    public String getMessageStatus() {
        return messageStatus;
    }

    public void setMessageStatus(String messageStatus) {
        this.messageStatus = messageStatus;
    }

    public List<String> getMessageStatuses() {
        return messageStatuses;
    }

    public void setMessageStatuses(List<String> messageStatuses) {
        this.messageStatuses = messageStatuses;
    }

    public String getNotificationStatus() {
        return notificationStatus;
    }

    public void setNotificationStatus(String notificationStatus) {
        this.notificationStatus = notificationStatus;
    }

    public String getFromPartyId() {
        return fromPartyId;
    }

    public void setFromPartyId(String fromPartyId) {
        this.fromPartyId = fromPartyId;
    }

    public String getToPartyId() {
        return toPartyId;
    }

    public void setToPartyId(String toPartyId) {
        this.toPartyId = toPartyId;
    }

    public String getRefToMessageId() {
        return refToMessageId;
    }

    public void setRefToMessageId(String refToMessageId) {
        this.refToMessageId = refToMessageId;
    }

    public String getOriginalSender() {
        return originalSender;
    }

    public void setOriginalSender(String originalSender) {
        this.originalSender = originalSender;
    }

    public String getFinalRecipient() {
        return finalRecipient;
    }

    public void setFinalRecipient(String finalRecipient) {
        this.finalRecipient = finalRecipient;
    }

    public Date getReceivedFrom() {
        return receivedFrom;
    }

    public void setReceivedFrom(Date receivedFrom) {
        this.receivedFrom = receivedFrom;
    }

    public Date getReceivedTo() {
        return receivedTo;
    }

    public void setReceivedTo(Date receivedTo) {
        this.receivedTo = receivedTo;
    }

    public Boolean getTestMessage() {
        return testMessage;
    }

    public void setTestMessage(Boolean testMessage) {
        this.testMessage = testMessage;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getServiceType() {
        return serviceType;
    }

    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getServiceValue() {
        return serviceValue;
    }

    public void setServiceValue(String serviceValue) {
        this.serviceValue = serviceValue;
    }

    public List<String> getFields() {
        return fields;
    }

    public void setFields(List<String> fields) {
        this.fields = fields;
    }

    public Long getCursorAfterEntityId() {
        return cursorAfterEntityId;
    }

    public void setCursorAfterEntityId(Long cursorAfterEntityId) {
        this.cursorAfterEntityId = cursorAfterEntityId;
    }

    public Long getCursorBeforeEntityId() {
        return cursorBeforeEntityId;
    }

    public void setCursorBeforeEntityId(Long cursorBeforeEntityId) {
        this.cursorBeforeEntityId = cursorBeforeEntityId;
    }
}
