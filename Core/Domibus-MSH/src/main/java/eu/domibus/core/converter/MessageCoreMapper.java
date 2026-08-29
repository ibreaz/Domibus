package eu.domibus.core.converter;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.model.*;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.core.message.attempt.MessageAttemptEntity;
import eu.domibus.web.rest.ro.MessageLogRO;
import org.mapstruct.AfterMapping;
import org.mapstruct.InheritInverseConfiguration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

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

    @Mapping(target = "entityId", source = "entityId")
    @Mapping(target = "messageId", source = "userMessage.messageId")
    @Mapping(target = "refToMessageId", source = "userMessage.refToMessageId")
    @Mapping(target = "conversationId", source = "userMessage.conversationId")
    @Mapping(target = "mpc", source = "userMessage.mpc.value")
    @Mapping(target = "testMessage", source = "userMessage.testMessage")
    @Mapping(target = "messageFragment", source = "userMessage.messageFragment")
    @Mapping(target = "sourceMessage", source = "userMessage.sourceMessage")
    @Mapping(target = "agreementRef", source = "userMessage.agreementRef.value")
    @Mapping(target = "agreementRefType", source = "userMessage.agreementRef.type")
    MessageLogInfo userMessageLogToMessageLogInfo(UserMessageLog userMessageLog);

    @AfterMapping
    default void setProperties(UserMessageLog userMessageLog, @MappingTarget MessageLogInfo target) {
        target.setMessageType(MessageType.USER_MESSAGE);
        if (userMessageLog != null) {
            if (userMessageLog.getMshRole() != null) {
                target.setMshRoleId(userMessageLog.getMshRole().getEntityId());
            }
            if (userMessageLog.getNotificationStatus() != null) {
                target.setNotificationStatusId(userMessageLog.getNotificationStatus().getEntityId());
            }

            UserMessage userMessage = userMessageLog.getUserMessage();
            if (userMessage != null) {
                if (userMessage.getPartyInfo() != null) {
                    if (userMessage.getPartyInfo().getFrom() != null) {
                        if (userMessage.getPartyInfo().getFrom().getFromPartyId() != null) {
                            target.setFromPartyIdPk(userMessage.getPartyInfo().getFrom().getFromPartyId().getEntityId());
                        }
                        if (userMessage.getPartyInfo().getFrom().getFromRole() != null) {
                            target.setFromRoleId(userMessage.getPartyInfo().getFrom().getFromRole().getEntityId());
                        }
                    }
                    if (userMessage.getPartyInfo().getTo() != null) {
                        if (userMessage.getPartyInfo().getTo().getToPartyId() != null) {
                            target.setToPartyIdPk(userMessage.getPartyInfo().getTo().getToPartyId().getEntityId());
                        }
                        if (userMessage.getPartyInfo().getTo().getToRole() != null) {
                            target.setToRoleId(userMessage.getPartyInfo().getTo().getToRole().getEntityId());
                        }
                    }
                }
                if (userMessage.getAction() != null) {
                    target.setActionId(userMessage.getAction().getEntityId());
                }
                if (userMessage.getService() != null) {
                    target.setServiceId(userMessage.getService().getEntityId());
                }
                if (userMessage.getAgreementRef() != null) {
                    target.setAgreementRefId(userMessage.getAgreementRef().getEntityId());
                    target.setAgreementRef(userMessage.getAgreementRef().getValue());
                    target.setAgreementRefType(userMessage.getAgreementRef().getType());
                }

                if (userMessage.getMessageProperties() != null) {
                    for (Property prop : userMessage.getMessageProperties()) {
                        if (MessageConstants.ORIGINAL_SENDER.equalsIgnoreCase(prop.getName())) {
                            target.setOriginalSender(prop.getValue());
                        } else if (MessageConstants.FINAL_RECIPIENT.equalsIgnoreCase(prop.getName())) {
                            target.setFinalRecipient(prop.getValue());
                        }
                    }
                }
            }
        }
    }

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
