package eu.domibus.ext.delegate.mapper;

import eu.domibus.api.util.DateUtil;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.web.rest.ro.MessageLogFilterRequestRO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;

// Removed import: Constants are duplicated here since they're package-private in MessageLogResource

/**
 * Mapper for message log entities and DTOs for plugin API.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@Mapper(componentModel = "spring", imports = {eu.domibus.api.model.MSHRole.class, eu.domibus.api.model.MessageType.class, eu.domibus.api.model.ProcessingType.class, eu.domibus.api.model.MessageStatus.class, eu.domibus.api.model.NotificationStatus.class})
public abstract class MessageLogExtMapper {

    // Filter property constants - duplicated from MessageLogResource since they're package-private
    private static final String PROPERTY_MESSAGE_ID = "messageId";
    private static final String PROPERTY_CONVERSATION_ID = "conversationId";
    private static final String PROPERTY_MSH_ROLE = "mshRole";
    private static final String PROPERTY_PROCESSING_TYPE = "processingType";
    private static final String PROPERTY_MESSAGE_STATUS = "messageStatus";
    private static final String PROPERTY_NOTIFICATION_STATUS = "notificationStatus";
    private static final String PROPERTY_FROM_PARTY_ID = "fromPartyId";
    private static final String PROPERTY_TO_PARTY_ID = "toPartyId";
    private static final String PROPERTY_REF_TO_MESSAGE_ID = "refToMessageId";
    private static final String PROPERTY_ORIGINAL_SENDER = "originalSender";
    private static final String PROPERTY_FINAL_RECIPIENT = "finalRecipient";
    private static final String PROPERTY_TEST_MESSAGE = "testMessage";
    private static final String PROPERTY_RECEIVED_FROM = "receivedFrom";
    private static final String PROPERTY_RECEIVED_TO = "receivedTo";

    @Autowired
    protected DateUtil dateUtil;

    /**
     * Converts MessageLogInfo to MessageLogDTO for plugin consumption.
     */
    @Mapping(target = "messageFragment", source = "messageFragment")
    @Mapping(target = "sourceMessage", source = "sourceMessage")
    @Mapping(target = "mshRole", expression = "java(enumToString(messageLogInfo.getMshRole()))")
    @Mapping(target = "messageType", expression = "java(enumToString(messageLogInfo.getMessageType()))")
    @Mapping(target = "processingType", expression = "java(enumToString(messageLogInfo.getProcessingType()))")
    @Mapping(target = "messageStatus", expression = "java(enumToString(messageLogInfo.getMessageStatus()))")
    @Mapping(target = "notificationStatus", expression = "java(enumToString(messageLogInfo.getNotificationStatus()))")
    public abstract MessageLogDTO toMessageLogDTO(MessageLogInfo messageLogInfo);

    /**
     * Convert enum to String (null-safe)
     */
    protected String enumToString(Enum<?> enumValue) {
        return enumValue != null ? enumValue.name() : null;
    }

    /**
     * Converts MessageLogFilterDTO to MessageLogFilterRequestRO for internal use.
     */
    public MessageLogFilterRequestRO toMessageLogFilterRequestRO(MessageLogFilterDTO filterDTO) {
        if (filterDTO == null) {
            return null;
        }

        MessageLogFilterRequestRO ro = new MessageLogFilterRequestRO();
        ro.setPage(filterDTO.getPage());
        ro.setPageSize(filterDTO.getPageSize());
        ro.setAsc(filterDTO.getAsc());
        ro.setOrderBy(filterDTO.getOrderBy());
        ro.setMessageId(filterDTO.getMessageId());
        ro.setConversationId(filterDTO.getConversationId());
        
        // Convert String enum values to actual enums
        ro.setMshRole(parseEnum(filterDTO.getMshRole(), eu.domibus.api.model.MSHRole.class));
        ro.setMessageType(parseEnum(filterDTO.getMessageType(), eu.domibus.api.model.MessageType.class));
        ro.setProcessingType(parseEnum(filterDTO.getProcessingType(), eu.domibus.api.model.ProcessingType.class));
        ro.setMessageStatus(parseEnum(filterDTO.getMessageStatus(), eu.domibus.api.model.MessageStatus.class));
        ro.setNotificationStatus(parseEnum(filterDTO.getNotificationStatus(), eu.domibus.api.model.NotificationStatus.class));
        
        ro.setFromPartyId(filterDTO.getFromPartyId());
        ro.setToPartyId(filterDTO.getToPartyId());
        ro.setRefToMessageId(filterDTO.getRefToMessageId());
        ro.setOriginalSender(filterDTO.getOriginalSender());
        ro.setFinalRecipient(filterDTO.getFinalRecipient());
        ro.setTestMessage(filterDTO.getTestMessage());
        ro.setAction(filterDTO.getAction());
        ro.setServiceType(filterDTO.getServiceType());
        ro.setServiceValue(filterDTO.getServiceValue());
        ro.setFields(filterDTO.getFields());
        ro.setApplyDefaultFilters(filterDTO.getApplyDefaultFilters());

        // Convert dates if present - using fromDate to convert to timestamp format
        if (filterDTO.getReceivedFrom() != null) {
            ro.setReceivedFrom(String.valueOf(filterDTO.getReceivedFrom().getTime()));
        }
        if (filterDTO.getReceivedTo() != null) {
            ro.setReceivedTo(String.valueOf(filterDTO.getReceivedTo().getTime()));
        }

        return ro;
    }

    /**
     * Parse String to enum (null-safe)
     */
    protected <T extends Enum<T>> T parseEnum(String value, Class<T> enumClass) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return Enum.valueOf(enumClass, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Creates a filter map from MessageLogFilterDTO.
     */
    public HashMap<String, Object> createFilterMap(MessageLogFilterDTO filterDTO, DateUtil dateUtil) {
        HashMap<String, Object> filters = new HashMap<>();

        if (filterDTO.getMessageId() != null) {
            filters.put(PROPERTY_MESSAGE_ID, filterDTO.getMessageId());
        }
        if (filterDTO.getConversationId() != null) {
            filters.put(PROPERTY_CONVERSATION_ID, filterDTO.getConversationId());
        }
        if (filterDTO.getMshRole() != null) {
            filters.put(PROPERTY_MSH_ROLE, parseEnum(filterDTO.getMshRole(), eu.domibus.api.model.MSHRole.class));
        }
        if (filterDTO.getProcessingType() != null) {
            filters.put(PROPERTY_PROCESSING_TYPE, parseEnum(filterDTO.getProcessingType(), eu.domibus.api.model.ProcessingType.class));
        }
        if (filterDTO.getMessageStatus() != null) {
            filters.put(PROPERTY_MESSAGE_STATUS, parseEnum(filterDTO.getMessageStatus(), eu.domibus.api.model.MessageStatus.class));
        }
        if (filterDTO.getNotificationStatus() != null) {
            filters.put(PROPERTY_NOTIFICATION_STATUS, parseEnum(filterDTO.getNotificationStatus(), eu.domibus.api.model.NotificationStatus.class));
        }
        if (filterDTO.getFromPartyId() != null) {
            filters.put(PROPERTY_FROM_PARTY_ID, filterDTO.getFromPartyId());
        }
        if (filterDTO.getToPartyId() != null) {
            filters.put(PROPERTY_TO_PARTY_ID, filterDTO.getToPartyId());
        }
        if (filterDTO.getRefToMessageId() != null) {
            filters.put(PROPERTY_REF_TO_MESSAGE_ID, filterDTO.getRefToMessageId());
        }
        if (filterDTO.getOriginalSender() != null) {
            filters.put(PROPERTY_ORIGINAL_SENDER, filterDTO.getOriginalSender());
        }
        if (filterDTO.getFinalRecipient() != null) {
            filters.put(PROPERTY_FINAL_RECIPIENT, filterDTO.getFinalRecipient());
        }
        if (filterDTO.getTestMessage() != null) {
            filters.put(PROPERTY_TEST_MESSAGE, filterDTO.getTestMessage());
        }
        if (filterDTO.getReceivedFrom() != null) {
            filters.put(PROPERTY_RECEIVED_FROM, filterDTO.getReceivedFrom());
        }
        if (filterDTO.getReceivedTo() != null) {
            filters.put(PROPERTY_RECEIVED_TO, filterDTO.getReceivedTo());
        }

        return filters;
    }
}
