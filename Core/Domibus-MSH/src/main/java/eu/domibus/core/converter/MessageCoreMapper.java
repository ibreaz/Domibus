package eu.domibus.core.converter;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.model.*;
import eu.domibus.core.message.attempt.MessageAttemptEntity;
import eu.domibus.web.rest.ro.MessageLogRO;
import org.mapstruct.InheritInverseConfiguration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * @author François Gautier
 * @since 5.0
 */
@Mapper(componentModel = "spring")
public interface MessageCoreMapper {

    @WithoutAudit
    @Mapping(target = "entityId", source = "id")
    @Mapping(target = "userMessage.messageId", source = "messageId")
    MessageAttemptEntity messageAttemptToMessageAttemptEntity(MessageAttempt messageAttempt);

    @InheritInverseConfiguration
    MessageAttempt messageAttemptEntityToMessageAttempt(MessageAttemptEntity messageAttemptEntity);

    MessageLogInfo messageLogROToMessageLogInfo(MessageLogRO messageLogRO);

    @Mapping(target = "canDownloadMessage", ignore = true)
    @Mapping(target = "canDownloadEnvelope", ignore = true)
    MessageLogRO messageLogInfoToMessageLogRO(MessageLogInfo messageLogInfo);

    List<MessageAttempt> messageAttemptEntityListToMessageAttemptList(List<MessageAttemptEntity> messageAttemptEntityList);

    default NotificationStatus notificationStatus(NotificationStatusEntity s) {
        return s.getStatus();
    }

    default MSHRole mshRole(MSHRoleEntity mshRoleEntity) {
        return mshRoleEntity.getRole();
    }

    default MSHRoleEntity mshRoleEntity(MSHRole notificationStatus) {
        MSHRoleEntity mshRoleEntity = new MSHRoleEntity();
        mshRoleEntity.setRole(notificationStatus);
        return mshRoleEntity;
    }
    default MessageStatus apiMessageStatus(MessageStatusEntity messageStatusEntity) {
        return messageStatusEntity.getMessageStatus();
    }

    default MessageStatusEntity apiMessageStatus(MessageStatus messageStatus) {
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(messageStatus);
        return messageStatusEntity;
    }

    default eu.domibus.common.MessageStatus messageStatus(MessageStatusEntity messageStatusEntity) {
        return eu.domibus.common.MessageStatus.valueOf(messageStatusEntity.getMessageStatus().name());
    }

    default MessageStatusEntity messageStatus(eu.domibus.common.MessageStatus messageStatus) {
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(MessageStatus.valueOf(messageStatus.name()));
        return messageStatusEntity;
    }

}
