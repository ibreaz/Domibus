package eu.domibus.ext.delegate.services.payload;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageLogService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.MSHRole;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.PayloadExtException;
import eu.domibus.ext.services.PayloadExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;

@Service
public class PayloadExtDelegate implements PayloadExtService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadExtDelegate.class);

    protected UserMessageValidatorSpi userMessageValidatorSpi;
    protected PartInfoService partInfoService;
    protected DomibusExtMapper domibusExtMapper;
    protected UserMessageService userMessageService;
    protected MessageSchedulingService messageSchedulingService;
    protected UserMessageLogService userMessageLogService;
    protected UserMessageSecurityService userMessageSecurityService;

    public PayloadExtDelegate(@Autowired(required = false) UserMessageValidatorSpi userMessageValidatorSpi,
                              PartInfoService partInfoService,
                              DomibusExtMapper domibusExtMapper,
                              UserMessageService userMessageService,
                              MessageSchedulingService messageSchedulingService,
                              UserMessageLogService userMessageLogService,
                              UserMessageSecurityService userMessageSecurityService) {
        this.userMessageValidatorSpi = userMessageValidatorSpi;
        this.partInfoService = partInfoService;
        this.domibusExtMapper = domibusExtMapper;
        this.userMessageService = userMessageService;
        this.messageSchedulingService = messageSchedulingService;
        this.userMessageLogService = userMessageLogService;
        this.userMessageSecurityService = userMessageSecurityService;
    }

    @Override
    public void validatePayload(InputStream payload, String mimeType) throws PayloadExtException {
        if (!isValidatorActive()) {
            throw new PayloadExtException(DomibusErrorCode.DOM_005, "Validation skipped: validator SPI is not active");
        }
        LOG.debug("Validating payload");
        userMessageValidatorSpi.validatePayload(payload, mimeType);
    }

    @Override
    public PartInfoDTO getPayload(Long messageEntityId, String cid) throws PayloadExtException {
        final UserMessage userMessage = userMessageService.getMessageEntity(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }
        return getPartInfoDTO(userMessage, cid);
    }

    @Override
    public PartInfoDTO getPayload(String messageId, MSHRole role, String cid) throws PayloadExtException {
        eu.domibus.api.model.MSHRole mshRole = role != null ? eu.domibus.api.model.MSHRole.valueOf(role.name()) : null;
        final UserMessage userMessage = userMessageService.getMessageEntity(messageId, mshRole);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId);
        }
        return getPartInfoDTO(userMessage, cid);
    }

    protected PartInfoDTO getPartInfoDTO(UserMessage userMessage, String cid) {
        MessageStatus messageStatus = userMessageLogService.getMessageStatus(userMessage.getEntityId());

        userMessageSecurityService.checkMessageAuthorization(userMessage);

        if (MessageStatus.DELETED == messageStatus) {
            throw new PayloadExtException(DomibusErrorCode.DOM_005, "The payloads for message [" + userMessage.getMessageId() + "] have been deleted");
        }

        final PartInfo partInfo = partInfoService.findPartInfo(userMessage.getEntityId(), cid);
        return domibusExtMapper.partInfoToDto(partInfo);
    }

    public boolean isValidatorActive() {
        return userMessageValidatorSpi != null;
    }

    @Override
    public void storePayloadContent(Long messageEntityId, String cid, byte[] content, String mimeType) throws PayloadExtException {
        LOG.info("Storing payload content for messageEntityId=[{}], cid=[{}], size=[{}] bytes", messageEntityId, cid, content.length);

        // Find the user message
        final UserMessage userMessage = userMessageService.getMessageEntity(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }

        // Check authorization
        userMessageSecurityService.checkMessageAuthorization(userMessage);

        // Check message status - only allow for CREATED status (draft messages)
        MessageStatus messageStatus = userMessageLogService.getMessageStatus(messageEntityId);
        if (messageStatus != MessageStatus.CREATED) {
            throw new PayloadExtException(DomibusErrorCode.DOM_005,
                "Cannot update payload for message [" + messageEntityId + "] with status [" + messageStatus + "]. Only CREATED messages can be updated.");
        }

        try {
            // Delegate to PartInfoService which handles the storage
            partInfoService.storePayloadContent(messageEntityId, cid, content, mimeType);
            LOG.info("Successfully stored payload content for messageEntityId=[{}], cid=[{}]", messageEntityId, cid);

            // Check if all payloads are ready and schedule sending if so
            // Note: scheduleIfAllPayloadsReady() only schedules if message status is CREATED
            // Messages in draft/manual mode remain in CREATED until explicitly triggered
            try {
                boolean scheduled = messageSchedulingService.scheduleIfAllPayloadsReady(messageEntityId);
                if (scheduled) {
                    LOG.info("Message auto-scheduled for sending after payload upload: messageEntityId=[{}]", messageEntityId);
                }
            } catch (Exception scheduleEx) {
                LOG.warn("Failed to schedule message after payload upload: messageEntityId=[{}], error=[{}]",
                        messageEntityId, scheduleEx.getMessage(), scheduleEx);
            }
        } catch (Exception e) {
            LOG.error("Failed to store payload content for messageEntityId=[{}], cid=[{}]: {}", messageEntityId, cid, e.getMessage(), e);
            throw new PayloadExtException(DomibusErrorCode.DOM_005,
                "Failed to store payload content: " + e.getMessage(), e);
        }
    }

    @Override
    @Transactional
    public boolean scheduleIfAllPayloadsReady(Long messageEntityId) throws PayloadExtException {
        LOG.info("Checking if all payloads ready and scheduling if so for messageEntityId=[{}]", messageEntityId);
        
        // Find the user message
        final UserMessage userMessage = userMessageService.getMessageEntity(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }

        // Check authorization
        userMessageSecurityService.checkMessageAuthorization(userMessage);

        try {
            // Delegate directly to MessageSchedulingService to avoid cycles through UserMessageService
            return messageSchedulingService.scheduleIfAllPayloadsReady(messageEntityId);
        } catch (Exception e) {
            LOG.error("Failed to schedule message [{}]: {}", messageEntityId, e.getMessage(), e);
            throw new PayloadExtException(DomibusErrorCode.DOM_005,
                "Failed to schedule message: " + e.getMessage(), e);
        }
    }
}
