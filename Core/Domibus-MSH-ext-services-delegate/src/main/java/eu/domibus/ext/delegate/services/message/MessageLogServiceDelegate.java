package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.MessagesLogService;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadProcessingSupport;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.OutOfScopeMessageAccessException;
import eu.domibus.api.util.DateUtil;
import eu.domibus.common.ErrorResult;
import eu.domibus.common.MSHRole;
import eu.domibus.ext.delegate.mapper.MessageLogExtMapper;
import eu.domibus.ext.domain.AttachmentDTO;
import eu.domibus.ext.domain.AttachmentContentStatusDTO;
import eu.domibus.ext.domain.MessageErrorDTO;
import eu.domibus.ext.domain.PayloadProcessingStateDTO;
import eu.domibus.ext.domain.PayloadTypeDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.MessageMonitorExtException;
import eu.domibus.ext.exceptions.OutOfScopeMessageAccessExtException;
import eu.domibus.ext.services.MessageLogExtService;
import eu.domibus.ext.services.MessageRetrieverExtService;
import eu.domibus.ext.services.UserMessageExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.Submission;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Delegate service for message log operations exposed to plugins.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class MessageLogServiceDelegate implements MessageLogExtService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageLogServiceDelegate.class);
    private static final List<String> OWNERSHIP_FIELDS = List.of("originalSender", "finalRecipient");
    private static final String ROLE_USER_OWNERSHIP_FILTER = "roleUserOriginalUser";

    private final MessagesLogService messagesLogService;
    private final MessageLogExtMapper messageLogExtMapper;
    private final DateUtil dateUtil;
    private final AuthUtils authUtils;
    private final MessageRetrieverExtService messageRetrieverExtService;
    private final PartInfoService partInfoService;
    private final UserMessageExtService userMessageExtService;
    private final UserMessageSecurityService userMessageSecurityService;

    private static final int DEFAULT_MESSAGES_SEARCH_INTERVAL_IN_MINUTES = 60;

    public MessageLogServiceDelegate(MessagesLogService messagesLogService,
                                     MessageLogExtMapper messageLogExtMapper,
                                     DateUtil dateUtil,
                                     AuthUtils authUtils,
                                     MessageRetrieverExtService messageRetrieverExtService,
                                     PartInfoService partInfoService,
                                     UserMessageExtService userMessageExtService,
                                     UserMessageSecurityService userMessageSecurityService) {
        this.messagesLogService = messagesLogService;
        this.messageLogExtMapper = messageLogExtMapper;
        this.dateUtil = dateUtil;
        this.authUtils = authUtils;
        this.messageRetrieverExtService = messageRetrieverExtService;
        this.partInfoService = partInfoService;
        this.userMessageExtService = userMessageExtService;
        this.userMessageSecurityService = userMessageSecurityService;
    }

    @Override
    public MessageLogResultDTO findMessages(MessageLogFilterDTO filter)
            throws AuthenticationExtException, MessageMonitorExtException {
        try {
            LOG.debug("Finding messages for plugin with filter [{}]", filter);

            // Check authentication
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();

            // Create filters
            HashMap<String, Object> filters = messageLogExtMapper.createFilterMap(filter, dateUtil);
            enforceRoleUserOwnershipFilter(filter, filters);

            // Query messages using cursor-based pagination
            MessageType messageType = parseMessageType(filter.getMessageType());
            Long cursorAfterEntityId = filter.getCursorAfterEntityId();
            Long cursorBeforeEntityId = filter.getCursorBeforeEntityId();
            int limit = filter.getLimit();
            List<String> fields = filter.getFields() != null ? filter.getFields() : new ArrayList<>();
            String orderBy = filter.getOrderBy();
            Boolean ascending = filter.getAsc();

            List<MessageLogInfo> messageLogInfos;
            if (cursorBeforeEntityId != null) {
                // Backward pagination: entityId < cursorBefore
                messageLogInfos = messagesLogService.findMessagesBefore(
                        messageType, cursorBeforeEntityId, limit, filters, fields, orderBy, ascending
                );
            } else if (cursorAfterEntityId != null) {
                // Forward pagination: entityId > cursor
                messageLogInfos = messagesLogService.findMessages(
                        messageType, cursorAfterEntityId, limit, filters, fields, orderBy, ascending
                );
            } else {
                // No cursor - first page
                messageLogInfos = messagesLogService.findMessages(
                        messageType, (Long) null, limit, filters, fields, orderBy, ascending
                );
            }

            // Convert to DTOs
            List<MessageLogDTO> messageLogs = messageLogInfos.stream()
                    .map(messageLogExtMapper::toMessageLogDTO)
                    .collect(Collectors.toList());

            // Batch load attachments and errors if requested in fields
            if (!fields.isEmpty() && !messageLogs.isEmpty()) {
                boolean loadAttachments = fields.contains(MessageLogExtService.FIELD_PAYLOAD_INFO);
                boolean loadMessageProperties = fields.contains(MessageLogExtService.FIELD_MESSAGE_PROPERTIES);
                boolean loadErrors = fields.contains(MessageLogExtService.FIELD_ERRORS) || fields.contains(MessageLogExtService.FIELD_FAILED) || fields.contains(MessageLogExtService.FIELD_RESTORED);

                if (loadAttachments) {
                    enrichWithAttachmentsBatch(messageLogs);
                }
                if (loadMessageProperties) {
                    enrichWithMessagePropertiesBatch(messageLogs);
                }
                if (loadErrors) {
                    enrichWithErrorsBatch(messageLogs);
                }
            }

            MessageLogResultDTO result = new MessageLogResultDTO();
            result.setMessageLogEntries(messageLogs);
            result.setPageSize(filter.getLimit());

            LOG.debug("Found [{}] messages matching filter", messageLogs.size());
            return result;

        } catch (AuthenticationExtException e) {
            throw e;
        } catch (Exception e) {
            LOG.error("Error retrieving message log", e);
            throw new MessageMonitorExtException("Error retrieving message log: " + e.getMessage(), e);
        }
    }

    @Override
    public MessageLogDTO getMessage(Long messageEntityId, List<String> fields)
            throws AuthenticationExtException, MessageMonitorExtException {
        try {
            LOG.debug("Getting message by entityId: {}", messageEntityId);

            // Check authentication
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();

            // Get message from Domibus service
            MessageLogInfo messageLogInfo = messagesLogService.getMessageByEntityId(messageEntityId, fields);
            if (messageLogInfo == null) {
                LOG.debug("No message found for entityId: {}", messageEntityId);
                return null;
            }

            // Convert to DTO
            MessageLogDTO messageLogDTO = messageLogExtMapper.toMessageLogDTO(messageLogInfo);

            populateOwnershipFieldsIfMissingForRoleUser(messageEntityId, messageLogDTO, fields);

            // Enforce role-user access to message details
            enforceMessageAccessForRoleUser(messageEntityId, messageLogDTO);

            // Lazy load attachments and errors if requested in fields
            if (fields != null && !fields.isEmpty()) {
                boolean loadAttachments = fields.contains(MessageLogExtService.FIELD_PAYLOAD_INFO);
                boolean loadMessageProperties = fields.contains(MessageLogExtService.FIELD_MESSAGE_PROPERTIES);
                boolean loadErrors = fields.contains(MessageLogExtService.FIELD_ERRORS) || fields.contains(MessageLogExtService.FIELD_FAILED) || fields.contains(MessageLogExtService.FIELD_RESTORED);

                LOG.info("getMessage() entityId={} - fields={}, loadMessageProperties={}, loadErrors={}", messageEntityId, fields, loadMessageProperties, loadErrors);

                if (loadAttachments) {
                    enrichWithAttachments(messageLogDTO);
                }
                if (loadMessageProperties) {
                    enrichWithMessageProperties(messageLogDTO);
                }
                if (loadErrors) {
                    enrichWithErrors(messageLogDTO);
                }
            }

            LOG.debug("Found message with entityId: {}, messageId: {}", messageEntityId, messageLogDTO.getMessageId());
            return messageLogDTO;

        } catch (AuthenticationExtException e) {
            throw e;
        } catch (Exception e) {
            LOG.error("Error retrieving message by entityId: {}", messageEntityId, e);
            throw new MessageMonitorExtException("Error retrieving message: " + e.getMessage(), e);
        }
    }

    private void enforceRoleUserOwnershipFilter(MessageLogFilterDTO filter, Map<String, Object> filters) throws AuthenticationExtException {
        String originalUser = authUtils.getOriginalUserOrNullIfAdmin();
        if (originalUser == null) {
            LOG.debug("No authenticated original user, skipping role-user ownership filter enforcement");
            return;
        }

        filters.put(ROLE_USER_OWNERSHIP_FILTER, originalUser);
        LOG.debug("Applied role-user ownership filter [{}] for original user [{}]", ROLE_USER_OWNERSHIP_FILTER, originalUser);
    }

    private void populateOwnershipFieldsIfMissingForRoleUser(Long messageEntityId, MessageLogDTO messageLogDTO, List<String> fields) {
        String originalUser = authUtils.getOriginalUserOrNullIfAdmin();
        if (originalUser == null) {
            LOG.debug("No authenticated original user, skipping ownership field enrichment for entityId [{}]", messageEntityId);
            return;
        }

        if (fields == null || fields.isEmpty()) {
            LOG.debug("Skipping ownership field enrichment for entityId [{}] because no explicit fields were requested", messageEntityId);
            return;
        }

        if (StringUtils.isNotBlank(messageLogDTO.getOriginalSender()) || StringUtils.isNotBlank(messageLogDTO.getFinalRecipient())) {
            LOG.debug("Skipping ownership field enrichment for entityId [{}] because ownership fields are already populated", messageEntityId);
            return;
        }

        MessageLogInfo fullMessageLogInfo = messagesLogService.getMessageByEntityId(messageEntityId, OWNERSHIP_FIELDS);
        if (fullMessageLogInfo == null) {
            LOG.debug("Skipping ownership field enrichment for entityId [{}] because no full message data was found", messageEntityId);
            return;
        }

        MessageLogDTO fullMessageLogDTO = messageLogExtMapper.toMessageLogDTO(fullMessageLogInfo);
        messageLogDTO.setOriginalSender(fullMessageLogDTO.getOriginalSender());
        messageLogDTO.setFinalRecipient(fullMessageLogDTO.getFinalRecipient());
    }

    private void enforceMessageAccessForRoleUser(Long messageEntityId, MessageLogDTO messageLogDTO) throws AuthenticationExtException {
        String originalUser = authUtils.getOriginalUserOrNullIfAdmin();
        if (originalUser == null) {
            LOG.debug("No authenticated original user, skipping access enforcement");
            return;
        }
        try {
            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(messageEntityId);
        } catch (OutOfScopeMessageAccessException e) {
            throw new OutOfScopeMessageAccessExtException(DomibusErrorCode.DOM_002, e.getMessage(), e);
        }
    }

    /**
     * Parse message type string to enum, defaulting to USER_MESSAGE
     */
    private MessageType parseMessageType(String messageTypeStr) {
        if (messageTypeStr == null || messageTypeStr.trim().isEmpty()) {
            return MessageType.USER_MESSAGE;
        }
        try {
            return MessageType.valueOf(messageTypeStr);
        } catch (IllegalArgumentException e) {
            LOG.warn("Invalid message type [{}], defaulting to USER_MESSAGE", messageTypeStr);
            return MessageType.USER_MESSAGE;
        }
    }

    /**
     * Enrich MessageLogDTO with attachments (payload info) by lazy loading from message retriever.
     */
    private void enrichWithAttachments(MessageLogDTO log) {
        try {
            String messageId = log.getMessageId();
            String mshRole = log.getMshRole();
            Long entityId = log.getEntityId();

            // Core source of truth for payload lifecycle is PartInfo.
            // Prefer PartInfo whenever entityId is available to avoid heuristic status derivation
            // from browsed Submission payloads.
            if (entityId != null) {
                enrichWithAttachmentsFromPartInfo(log, entityId);
                return;
            }

            if (messageId == null) {
                LOG.warn("Cannot load attachments: messageId is null");
                return;
            }

            MSHRole role = parseMSHRole(mshRole);
            if (role == null) {
                LOG.warn("Cannot load attachments via message browse: invalid mshRole [{}]. Falling back to PartInfo by entityId [{}]", mshRole, entityId);
                enrichWithAttachmentsFromPartInfo(log, entityId);
                return;
            }

            // Browse message to get Submission with payloads
            Submission submission = messageRetrieverExtService.browseMessage(messageId, role);

            if (submission != null && submission.getPayloads() != null) {
                List<AttachmentDTO> attachments = submission.getPayloads().stream()
                        .map(this::getAttachment)
                        .collect(Collectors.toList());
                log.setAttachments(attachments);
                LOG.debug("Loaded [{}] attachments for message [{}]", attachments.size(), messageId);
            }
        } catch (MessageNotFoundException e) {
            LOG.warn("Message not found while loading attachments for messageId [{}]: {}", log.getMessageId(), e.getMessage());
        } catch (Exception e) {
            LOG.error("Error loading attachments for messageId [{}]: {}", log.getMessageId(), e.getMessage(), e);
        }
    }

    private void enrichWithAttachmentsFromPartInfo(MessageLogDTO log, Long entityId) {
        if (entityId == null) {
            LOG.warn("Cannot load attachments from PartInfo: entityId is null");
            return;
        }

        Map<Long, List<PartInfo>> partInfosByMessageId = partInfoService.findPartInfoForMessages(Collections.singletonList(entityId));
        List<PartInfo> partInfos = partInfosByMessageId.get(entityId);
        if (partInfos == null || partInfos.isEmpty()) {
            log.setAttachments(Collections.emptyList());
            LOG.debug("No PartInfo attachments found for entityId [{}]", entityId);
            return;
        }

        List<AttachmentDTO> attachments = partInfos.stream()
                .map(this::convertPartInfoToAttachment)
                .collect(Collectors.toList());
        log.setAttachments(attachments);
        LOG.debug("Loaded [{}] attachments from PartInfo for entityId [{}]", attachments.size(), entityId);
    }

    private void enrichWithMessageProperties(MessageLogDTO log) {
        String messageId = log.getMessageId();
        if (StringUtils.isBlank(messageId)) {
            LOG.warn("Cannot load message properties: messageId is blank");
            return;
        }

        MSHRole mshRole = parseMSHRole(log.getMshRole());
        if (mshRole == null) {
            LOG.warn("Cannot load message properties: invalid mshRole [{}] for messageId [{}]", log.getMshRole(), messageId);
            return;
        }

        try {
            UserMessageDTO userMessage = userMessageExtService.getMessage(messageId, mshRole);
            if (userMessage == null) {
                LOG.debug("No UserMessage found while loading message properties for messageId [{}] and mshRole [{}]", messageId, mshRole);
                return;
            }

            log.setMessageProperties(userMessage.getMessageProperties());
            int propertyCount = userMessage.getMessageProperties() != null && userMessage.getMessageProperties().getProperty() != null ? userMessage.getMessageProperties().getProperty().size() : 0;
            LOG.debug("Loaded [{}] message properties for messageId [{}] and mshRole [{}]", propertyCount, messageId, mshRole);
        } catch (MessageNotFoundException e) {
            LOG.warn("Message not found while loading message properties for messageId [{}] and mshRole [{}]: {}", messageId, mshRole, e.getMessage());
        }
    }

    private void enrichWithMessagePropertiesBatch(List<MessageLogDTO> messageLogs) {
        for (MessageLogDTO messageLog : messageLogs) {
            enrichWithMessageProperties(messageLog);
        }
    }

    private AttachmentDTO getAttachment(Submission.Payload payload) {
        AttachmentDTO attachment = new AttachmentDTO();
        attachment.setContentId(payload.getContentId());
        attachment.setMimeType(payload.getPayloadDatahandler() != null ?
                payload.getPayloadDatahandler().getContentType() : null);
        attachment.setDescription(payload.getDescription() != null ?
                payload.getDescription().getValue() : null);
        attachment.setInBody(payload.isInBody());

        PayloadType payloadType = resolvePayloadType(payload);
        PayloadProcessingState payloadProcessingState = resolvePayloadProcessingState(payload, payloadType);

        attachment.setType(payloadType != null ? PayloadTypeDTO.valueOf(payloadType.name()) : null);
        attachment.setProcessingState(payloadProcessingState != null ? PayloadProcessingStateDTO.valueOf(payloadProcessingState.name()) : null);
        attachment.setProcessingDetail(resolveProcessingDetail(payloadType, payloadProcessingState));
        attachment.setContentStatus(determineLegacyContentStatus(payloadType, payloadProcessingState));

        return attachment;
    }

    /**
     * Enrich MessageLogDTO with error logs by lazy loading from message retriever.
     */
    private void enrichWithErrors(MessageLogDTO log) {
        try {
            String messageId = log.getMessageId();
            String mshRole = log.getMshRole();

            if (messageId == null) {
                LOG.warn("Cannot load errors: messageId is null");
                return;
            }

            MSHRole role = parseMSHRole(mshRole);
            if (role == null) {
                LOG.warn("Cannot load errors: invalid mshRole [{}]", mshRole);
                return;
            }

            List<? extends ErrorResult> errorResults = messageRetrieverExtService.getErrorsForMessage(messageId, role);

            if (errorResults != null && !errorResults.isEmpty()) {
                List<MessageErrorDTO> errors = errorResults.stream()
                        .map(MessageLogServiceDelegate::getMessageError)
                        .collect(Collectors.toList());
                log.setErrors(errors);
                LOG.debug("Loaded [{}] errors for message [{}]", errors.size(), messageId);
            }
        } catch (MessageNotFoundException e) {
            LOG.warn("Message not found while loading errors for messageId [{}]: {}", log.getMessageId(), e.getMessage());
        } catch (Exception e) {
            LOG.error("Error loading errors for messageId [{}]: {}", log.getMessageId(), e.getMessage(), e);
        }
    }

    private static MessageErrorDTO getMessageError(ErrorResult errorResult) {
        MessageErrorDTO error = new MessageErrorDTO();
        error.setId(errorResult.getEntityId());
        error.setErrorCode(errorResult.getErrorCode() != null ?
                errorResult.getErrorCode().getErrorCodeName() : null);
        error.setErrorDetail(errorResult.getErrorDetail());
        error.setTimestamp(errorResult.getTimestamp());
        error.setNotified(errorResult.getNotified());
        error.setMessageInErrorId(errorResult.getMessageInErrorId());
        error.setErrorSignalMessageId(errorResult.getErrorSignalMessageId());
        if (errorResult.getMshRole() != null) {
            error.setMshRole(errorResult.getMshRole().name());
        }
        return error;
    }

    /**
     * Parse MSHRole string to enum.
     */
    private MSHRole parseMSHRole(String mshRole) {
        if (mshRole == null) return null;
        try {
            return MSHRole.valueOf(mshRole);
        } catch (IllegalArgumentException e) {
            LOG.warn("Invalid MSHRole value: {}", mshRole);
            return null;
        }
    }

    private PayloadType resolvePayloadType(Submission.Payload payload) {
        if (payload.getFilepath() != null && !payload.getFilepath().isEmpty()) {
            return PayloadType.REFERENCE;
        }

        if (payload.getPayloadDatahandler() != null) {
            return PayloadType.INLINE;
        }

        return PayloadType.MANUAL_UPLOAD;
    }

    private PayloadProcessingState resolvePayloadProcessingState(Submission.Payload payload, PayloadType payloadType) {
        if (payload == null || payloadType == null) {
            return null;
        }

        if (payload.getPayloadDatahandler() != null) {
            return PayloadProcessingState.COMPLETED;
        }

        return PayloadProcessingState.NOT_STARTED;
    }

    private String resolveProcessingDetail(PayloadType payloadType, PayloadProcessingState processingState) {
        return PayloadProcessingSupport.defaultProcessingDetail(payloadType, processingState);
    }

    /**
     * Batch load attachments for multiple messages efficiently.
     * This reduces N+1 queries to just 2 queries (messages + attachments).
     */
    private void enrichWithAttachmentsBatch(List<MessageLogDTO> messageLogs) {
        try {
            // Collect all entity IDs
            List<Long> entityIds = messageLogs.stream()
                    .map(MessageLogDTO::getEntityId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            if (entityIds.isEmpty()) {
                LOG.debug("No entity IDs to load attachments for");
                return;
            }

            // Batch load all PartInfos in a single query
            Map<Long, List<PartInfo>> partInfosByMessageId = partInfoService.findPartInfoForMessages(entityIds);

            LOG.debug("Batch loaded attachments for [{}] messages", entityIds.size());

            // Enrich each message log with its attachments
            messageLogs.forEach(log -> {
                Long entityId = log.getEntityId();
                if (entityId != null && partInfosByMessageId.containsKey(entityId)) {
                    List<PartInfo> partInfos = partInfosByMessageId.get(entityId);
                    List<AttachmentDTO> attachments = partInfos.stream()
                            .map(this::convertPartInfoToAttachment)
                            .collect(Collectors.toList());
                    log.setAttachments(attachments);
                }
            });

        } catch (Exception e) {
            LOG.error("Error batch loading attachments: {}", e.getMessage(), e);
        }
    }

    /**
     * Convert PartInfo entity to Attachment DTO.
     */
    private AttachmentDTO convertPartInfoToAttachment(PartInfo partInfo) {
        AttachmentDTO attachment = new AttachmentDTO();
        attachment.setContentId(partInfo.getHref());
        attachment.setMimeType(partInfo.getMime());
        attachment.setDescription(partInfo.getDescription() != null ? partInfo.getDescription().getValue() : null);
        attachment.setInBody(partInfo.isInBody());
        attachment.setType(partInfo.getType() != null ? PayloadTypeDTO.valueOf(partInfo.getType().name()) : null);
        attachment.setProcessingState(partInfo.getProcessingState() != null ? PayloadProcessingStateDTO.valueOf(partInfo.getProcessingState().name()) : null);
        attachment.setProcessingDetail(partInfo.getProcessingDetail());

        // Derive legacy content status from (payloadType, payloadProcessingState) with deterministic fallback.
        AttachmentContentStatusDTO status = determineLegacyContentStatus(partInfo);
        attachment.setContentStatus(status);

        return attachment;
    }

    private AttachmentContentStatusDTO determineLegacyContentStatus(PartInfo partInfo) {
        return determineLegacyContentStatus(partInfo.getType(), partInfo.getProcessingState());
    }

    private AttachmentContentStatusDTO determineLegacyContentStatus(PayloadType payloadType, PayloadProcessingState processingState) {

        if (processingState == PayloadProcessingState.COMPLETED) {
            return AttachmentContentStatusDTO.AVAILABLE;
        }

        if (payloadType == null) {
            return null;
        }

        if (processingState == PayloadProcessingState.IN_PROGRESS) {
            return switch (payloadType) {
                case MANUAL_UPLOAD -> AttachmentContentStatusDTO.UPLOADING;
                case REFERENCE -> AttachmentContentStatusDTO.DOWNLOADING;
                default -> null;
            };
        }

        if (processingState == PayloadProcessingState.FAILED) {
            return switch (payloadType) {
                case MANUAL_UPLOAD -> AttachmentContentStatusDTO.UPLOAD_FAILED;
                case REFERENCE -> AttachmentContentStatusDTO.DOWNLOAD_FAILED;
                default -> null;
            };
        }

        if (processingState == PayloadProcessingState.NOT_STARTED) {
            return switch (payloadType) {
                case REFERENCE -> AttachmentContentStatusDTO.DOWNLOADING;
                case MANUAL_UPLOAD -> AttachmentContentStatusDTO.MISSING;
                default -> null;
            };
        }

        return switch (payloadType) {
            case INLINE -> AttachmentContentStatusDTO.AVAILABLE;
            case REFERENCE -> AttachmentContentStatusDTO.DOWNLOADING;
            case MANUAL_UPLOAD -> AttachmentContentStatusDTO.MISSING;
            default -> null;
        };
    }

    /**
     * Batch load errors for multiple messages efficiently.
     * This reduces N+1 queries to fewer queries.
     */
    private void enrichWithErrorsBatch(List<MessageLogDTO> messageLogs) {
        // For now, we still need to call getErrorsForMessage individually
        // because MessageRetrieverExtService doesn't have a batch method
        // Future enhancement: add batch error retrieval to MessageRetrieverExtService
        messageLogs.forEach(log -> {
            try {
                enrichWithErrors(log);
            } catch (Exception e) {
                LOG.error("Error loading errors for message [{}]: {}", log.getMessageId(), e.getMessage());
            }
        });
    }
}

