package eu.domibus.ext.domain.messagelog;

import eu.domibus.ext.domain.AttachmentDTO;
import eu.domibus.ext.domain.MessagePropertiesDTO;
import eu.domibus.ext.domain.MessageErrorDTO;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * DTO representing a message log entry for plugins.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class MessageLogDTO implements Serializable {

    private Long entityId;
    private String messageId;
    private String conversationId;
    private String mpc;
    private String fromPartyId;
    private String fromPartyIdType;
    private String fromRole;
    private String toPartyId;
    private String toPartyIdType;
    private String toRole;

    private String messageStatus;
    private String notificationStatus;
    private String mshRole;
    private String messageType;
    private String processingType;
    
    // Lazy-loaded collections (populated on demand)
    private List<AttachmentDTO> attachments;
    private List<MessageErrorDTO> errors;
    private MessagePropertiesDTO messageProperties;

    private Date deleted;
    private Date received;
    private Date downloaded;

    private int sendAttempts;
    private int sendAttemptsMax;
    private Date nextAttempt;
    private String nextAttemptTimezoneId;
    private Integer nextAttemptOffsetSeconds;

    private String originalSender;
    private String finalRecipient;
    private String refToMessageId;

    private Date failed;
    private Date restored;
    private Boolean testMessage;
    private Boolean messageFragment;
    private Boolean sourceMessage;
    private Boolean autoSendIfComplete;

    private String action;
    private String serviceType;
    private String serviceValue;
    private String agreementRef;
    private String agreementRefType;
    private String pluginType;

    private Long partLength;
    private Date archived;
    private Date exported;
    private Date acknowledged;
    private String securityProfile;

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

    public String getMpc() {
        return mpc;
    }

    public void setMpc(String mpc) {
        this.mpc = mpc;
    }

    public String getFromPartyId() {
        return fromPartyId;
    }

    public void setFromPartyId(String fromPartyId) {
        this.fromPartyId = fromPartyId;
    }

    public String getFromPartyIdType() {
        return fromPartyIdType;
    }

    public void setFromPartyIdType(String fromPartyIdType) {
        this.fromPartyIdType = fromPartyIdType;
    }

    public String getFromRole() {
        return fromRole;
    }

    public void setFromRole(String fromRole) {
        this.fromRole = fromRole;
    }

    public String getToPartyId() {
        return toPartyId;
    }

    public void setToPartyId(String toPartyId) {
        this.toPartyId = toPartyId;
    }

    public String getToPartyIdType() {
        return toPartyIdType;
    }

    public void setToPartyIdType(String toPartyIdType) {
        this.toPartyIdType = toPartyIdType;
    }

    public String getToRole() {
        return toRole;
    }

    public void setToRole(String toRole) {
        this.toRole = toRole;
    }

    public String getMessageStatus() {
        return messageStatus;
    }

    public void setMessageStatus(String messageStatus) {
        this.messageStatus = messageStatus;
    }

    public String getNotificationStatus() {
        return notificationStatus;
    }

    public void setNotificationStatus(String notificationStatus) {
        this.notificationStatus = notificationStatus;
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

    public MessagePropertiesDTO getMessageProperties() {
        return messageProperties;
    }

    public void setMessageProperties(MessagePropertiesDTO messageProperties) {
        this.messageProperties = messageProperties;
    }

    public Date getDeleted() {
        return deleted;
    }

    public void setDeleted(Date deleted) {
        this.deleted = deleted;
    }

    public Date getReceived() {
        return received;
    }

    public void setReceived(Date received) {
        this.received = received;
    }

    public Date getDownloaded() {
        return downloaded;
    }

    public void setDownloaded(Date downloaded) {
        this.downloaded = downloaded;
    }

    public int getSendAttempts() {
        return sendAttempts;
    }

    public void setSendAttempts(int sendAttempts) {
        this.sendAttempts = sendAttempts;
    }

    public int getSendAttemptsMax() {
        return sendAttemptsMax;
    }

    public void setSendAttemptsMax(int sendAttemptsMax) {
        this.sendAttemptsMax = sendAttemptsMax;
    }

    public Date getNextAttempt() {
        return nextAttempt;
    }

    public void setNextAttempt(Date nextAttempt) {
        this.nextAttempt = nextAttempt;
    }

    public String getNextAttemptTimezoneId() {
        return nextAttemptTimezoneId;
    }

    public void setNextAttemptTimezoneId(String nextAttemptTimezoneId) {
        this.nextAttemptTimezoneId = nextAttemptTimezoneId;
    }

    public Integer getNextAttemptOffsetSeconds() {
        return nextAttemptOffsetSeconds;
    }

    public void setNextAttemptOffsetSeconds(Integer nextAttemptOffsetSeconds) {
        this.nextAttemptOffsetSeconds = nextAttemptOffsetSeconds;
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

    public String getRefToMessageId() {
        return refToMessageId;
    }

    public void setRefToMessageId(String refToMessageId) {
        this.refToMessageId = refToMessageId;
    }

    public Date getFailed() {
        return failed;
    }

    public void setFailed(Date failed) {
        this.failed = failed;
    }

    public Date getRestored() {
        return restored;
    }

    public void setRestored(Date restored) {
        this.restored = restored;
    }

    public Boolean getTestMessage() {
        return testMessage;
    }

    public void setTestMessage(Boolean testMessage) {
        this.testMessage = testMessage;
    }

    public Boolean getMessageFragment() {
        return messageFragment;
    }

    public void setMessageFragment(Boolean messageFragment) {
        this.messageFragment = messageFragment;
    }

    public Boolean getSourceMessage() {
        return sourceMessage;
    }

    public void setSourceMessage(Boolean sourceMessage) {
        this.sourceMessage = sourceMessage;
    }

    public Boolean getAutoSendIfComplete() {
        return autoSendIfComplete;
    }

    public void setAutoSendIfComplete(Boolean autoSendIfComplete) {
        this.autoSendIfComplete = autoSendIfComplete;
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

    public String getPluginType() {
        return pluginType;
    }

    public void setPluginType(String pluginType) {
        this.pluginType = pluginType;
    }

    public Long getPartLength() {
        return partLength;
    }

    public void setPartLength(Long partLength) {
        this.partLength = partLength;
    }

    public Date getArchived() {
        return archived;
    }

    public void setArchived(Date archived) {
        this.archived = archived;
    }

    public Date getExported() {
        return exported;
    }

    public void setExported(Date exported) {
        this.exported = exported;
    }

    public Date getAcknowledged() {
        return acknowledged;
    }

    public void setAcknowledged(Date acknowledged) {
        this.acknowledged = acknowledged;
    }

    public String getSecurityProfile() {
        return securityProfile;
    }

    public void setSecurityProfile(String securityProfile) {
        this.securityProfile = securityProfile;
    }

    public List<AttachmentDTO> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<AttachmentDTO> attachments) {
        this.attachments = attachments;
    }

    public List<MessageErrorDTO> getErrors() {
        return errors;
    }

    public void setErrors(List<MessageErrorDTO> errors) {
        this.errors = errors;
    }

    public Long getEntityId() {
        return entityId;
    }

    public void setEntityId(Long entityId) {
        this.entityId = entityId;
    }

    public String getAgreementRef() {
        return agreementRef;
    }

    public void setAgreementRef(String agreementRef) {
        this.agreementRef = agreementRef;
    }

    public String getAgreementRefType() {
        return agreementRefType;
    }

    public void setAgreementRefType(String agreementRefType) {
        this.agreementRefType = agreementRefType;
    }
}
