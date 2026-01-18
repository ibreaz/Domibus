package eu.domibus.ext.delegate.services.payload;

import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.message.PayloadUploadOrchestratorService;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageLogService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.MSHRole;
import eu.domibus.common.PayloadType;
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
    protected PayloadUploadOrchestratorService payloadUploadOrchestratorService;
    protected MessageSchedulingService messageSchedulingService;
    protected UserMessageLogService userMessageLogService;
    protected UserMessageSecurityService userMessageSecurityService;

    public PayloadExtDelegate(@Autowired(required = false) UserMessageValidatorSpi userMessageValidatorSpi,
                              PartInfoService partInfoService,
                              DomibusExtMapper domibusExtMapper,
                              UserMessageService userMessageService,
                              PayloadUploadOrchestratorService payloadUploadOrchestratorService,
                              MessageSchedulingService messageSchedulingService,
                              UserMessageLogService userMessageLogService,
                              UserMessageSecurityService userMessageSecurityService) {
        this.userMessageValidatorSpi = userMessageValidatorSpi;
        this.partInfoService = partInfoService;
        this.domibusExtMapper = domibusExtMapper;
        this.userMessageService = userMessageService;
        this.payloadUploadOrchestratorService = payloadUploadOrchestratorService;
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
        UserMessage userMessage = validateAndGetUserMessage(messageEntityId);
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
        // Load binary content into DataHandler before returning
        if (partInfo != null) {
            partInfoService.loadBinaryData(partInfo);
        }
        return domibusExtMapper.partInfoToDto(partInfo);
    }

    public boolean isValidatorActive() {
        return userMessageValidatorSpi != null;
    }

    /**
     * Validates and retrieves a UserMessage by its entity ID.
     * 
     * Performs two critical checks:
     * 1. Message existence validation
     * 2. Security authorization check
     * 
     * This method centralizes the common validation pattern used across multiple operations,
     * eliminating code duplication and ensuring consistent security enforcement.
     * 
     * @param messageEntityId The entity ID of the message to retrieve
     * @return The validated UserMessage
     * @throws MessageNotFoundException if message doesn't exist
     * @throws PayloadExtException if authorization check fails
     */
    private UserMessage validateAndGetUserMessage(Long messageEntityId) {
        final UserMessage userMessage = userMessageService.getMessageEntity(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }
        userMessageSecurityService.checkMessageAuthorization(userMessage);
        return userMessage;
    }

    /**
     * Stores payload content for a message attachment.
     * 
     * CRITICAL TRANSACTIONAL BOUNDARY:
     * This method creates a transaction that encompasses:
     * - Payload storage (PartInfoService.storePayloadContent)
     * - Message scheduling (MessageSchedulingService.scheduleIfAllPayloadsReady)
     * 
     * If scheduling fails, the payload storage is rolled back to prevent orphaned payloads.
     * Propagation.REQUIRED ensures the transaction is propagated to called services.
     * 
     * @param messageEntityId the message entity ID
     * @param cid the content ID of the payload
     * @param content the payload content bytes
     * @param mimeType the MIME type of the payload
     * @throws PayloadExtException if storage or scheduling fails
     */
    @Override
    @Transactional
    public void storePayloadContent(Long messageEntityId, String cid, byte[] content, String mimeType, PayloadType payloadType) throws PayloadExtException {
        LOG.info("Storing payload content for messageEntityId=[{}], cid=[{}], size=[{}] bytes, payloadType=[{}]", messageEntityId, cid, content.length, payloadType);

        // Validate message existence and authorization
        UserMessage userMessage = validateAndGetUserMessage(messageEntityId);

        // Check message status - only allow for CREATED status (draft messages)
        MessageStatus messageStatus = userMessageLogService.getMessageStatus(messageEntityId);
        if (messageStatus != MessageStatus.CREATED) {
            throw new PayloadExtException(DomibusErrorCode.DOM_005,
                "Cannot update payload for message [" + messageEntityId + "] with status [" + messageStatus + "]. Only CREATED messages can be updated.");
        }

        try {
            // Convert PayloadType from plugin API to internal API
            eu.domibus.api.model.PayloadType internalPayloadType = 
                eu.domibus.api.model.PayloadType.valueOf(payloadType.name());
            
            // Use orchestrator for storage + scheduling in a single transaction
            payloadUploadOrchestratorService.storePayloadAndSchedeIfReady(
                    messageEntityId,
                    cid,
                    content,
                    mimeType,
                    internalPayloadType);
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
        
        // Validate message existence and authorization
        UserMessage userMessage = validateAndGetUserMessage(messageEntityId);

        try {
            // Delegate directly to MessageSchedulingService to avoid cycles through UserMessageService
            return messageSchedulingService.scheduleIfAllPayloadsReady(userMessage);
        } catch (Exception e) {
            LOG.error("Failed to schedule message [{}]: {}", messageEntityId, e.getMessage(), e);
            throw new PayloadExtException(DomibusErrorCode.DOM_005,
                "Failed to schedule message: " + e.getMessage(), e);
        }
    }
}
