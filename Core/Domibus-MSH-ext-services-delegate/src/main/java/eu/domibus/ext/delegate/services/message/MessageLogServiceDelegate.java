package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.MessagesLogService;
import eu.domibus.common.ErrorResult;
import eu.domibus.common.MSHRole;
import eu.domibus.ext.delegate.mapper.MessageLogExtMapper;
import eu.domibus.ext.domain.Attachment;
import eu.domibus.ext.domain.MessageError;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.MessageMonitorExtException;
import eu.domibus.ext.services.MessageLogExtService;
import eu.domibus.ext.services.MessageRetrieverExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.Submission;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Delegate service for message log operations exposed to plugins.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class MessageLogServiceDelegate implements MessageLogExtService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageLogServiceDelegate.class);

    private final MessagesLogService messagesLogService;
    private final MessageLogExtMapper messageLogExtMapper;
    private final DateUtil dateUtil;
    private final AuthUtils authUtils;
    private final MessageRetrieverExtService messageRetrieverExtService;
    private final PartInfoService partInfoService;
    
    private static final int DEFAULT_MESSAGES_SEARCH_INTERVAL_IN_MINUTES = 60;

    public MessageLogServiceDelegate(MessagesLogService messagesLogService,
                                      MessageLogExtMapper messageLogExtMapper,
                                      DateUtil dateUtil,
                                      AuthUtils authUtils,
                                      MessageRetrieverExtService messageRetrieverExtService,
                                      PartInfoService partInfoService) {
        this.messagesLogService = messagesLogService;
        this.messageLogExtMapper = messageLogExtMapper;
        this.dateUtil = dateUtil;
        this.authUtils = authUtils;
        this.messageRetrieverExtService = messageRetrieverExtService;
        this.partInfoService = partInfoService;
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

            // Apply default time filters if requested and no time range specified
//            if (Boolean.TRUE.equals(filter.getApplyDefaultFilters()) &&
//                filter.getReceivedFrom() == null && filter.getReceivedTo() == null) {
//                applyDefaultTimeFilter(filters);
//            }

            // Query messages using cursor-based pagination
            MessageType messageType = parseMessageType(filter.getMessageType());
            Long cursorEntityId = filter.getCursorEntityId();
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
            } else if (cursorEntityId != null) {
                // Forward pagination: entityId > cursor
                messageLogInfos = messagesLogService.findMessages(
                        messageType, cursorEntityId, limit, filters, fields, orderBy, ascending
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
                boolean loadAttachments = fields.contains("payload_info");
                boolean loadErrors = fields.contains("errors") || fields.contains("failed") || fields.contains("restored");
                
                if (loadAttachments) {
                    enrichWithAttachmentsBatch(messageLogs);
                }
                if (loadErrors) {
                    enrichWithErrorsBatch(messageLogs);
                }
            }

            MessageLogResultDTO result = new MessageLogResultDTO();
            result.setMessageLogEntries(messageLogs);
//            result.setPage(filter.getPage());
            result.setPageSize(filter.getLimit());

            LOG.debug("Found [{}] messages matching filter", messageLogs.size());
            return result;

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

            // Lazy load attachments and errors if requested in fields
            if (fields != null && !fields.isEmpty()) {
                boolean loadAttachments = fields.contains("payload_info");
                boolean loadErrors = fields.contains("errors") || fields.contains("failed") || fields.contains("restored");

                LOG.info("getMessage() entityId={} - fields={}, loadErrors={}", messageEntityId, fields, loadErrors);

                if (loadAttachments) {
                    enrichWithAttachments(messageLogDTO);
                }
                if (loadErrors) {
                    enrichWithErrors(messageLogDTO);
                }
            }

            LOG.debug("Found message with entityId: {}, messageId: {}", messageEntityId, messageLogDTO.getMessageId());
            return messageLogDTO;

        } catch (Exception e) {
            LOG.error("Error retrieving message by entityId: {}", messageEntityId, e);
            throw new MessageMonitorExtException("Error retrieving message: " + e.getMessage(), e);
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
     * Apply default time filter (last 60 minutes)
     */
//    private void applyDefaultTimeFilter(HashMap<String, Object> filters) {
//        java.util.Date now = new java.util.Date();
//        java.util.Date fromDate = dateUtil.getDateMinutesAgo(DEFAULT_MESSAGES_SEARCH_INTERVAL_IN_MINUTES);
//        filters.put("receivedFrom", fromDate);
//        filters.put("receivedTo", now);
//        LOG.debug("Applied default time filter: from [{}] to [{}]", fromDate, now);
//    }

    /**
     * Enrich MessageLogDTO with attachments (payload info) by lazy loading from message retriever.
     */
    private void enrichWithAttachments(MessageLogDTO log) {
        try {
            String messageId = log.getMessageId();
            String mshRole = log.getMshRole();
            
            if (messageId == null) {
                LOG.warn("Cannot load attachments: messageId is null");
                return;
            }
            
            MSHRole role = parseMSHRole(mshRole);
            if (role == null) {
                LOG.warn("Cannot load attachments: invalid mshRole [{}]", mshRole);
                return;
            }
            
            // Browse message to get Submission with payloads
            Submission submission = messageRetrieverExtService.browseMessage(messageId, role);
            
            if (submission != null && submission.getPayloads() != null) {
                List<Attachment> attachments = submission.getPayloads().stream()
                        .map(payload -> {
                            Attachment attachment = new Attachment();
                            attachment.setContentId(payload.getContentId());
                            attachment.setMimeType(payload.getPayloadDatahandler() != null ? 
                                    payload.getPayloadDatahandler().getContentType() : null);
                            attachment.setDescription(payload.getDescription() != null ? 
                                    payload.getDescription().getValue() : null);
                            attachment.setInBody(payload.isInBody());
                            
                            // Calculate content status based on payload availability
                            // Simplified logic: check if DataHandler has content
                            // Future enhancement: check PartInfo.binaryData, fileName, file existence
                            String status = determineContentStatus(payload);
                            attachment.setContentStatus(status);
                            
                            return attachment;
                        })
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
                List<MessageError> errors = errorResults.stream()
                        .map(errorResult -> {
                            MessageError error = new MessageError();
                            error.setId(errorResult.getEntityId());
                            error.setErrorCode(errorResult.getErrorCode() != null ? 
                                    errorResult.getErrorCode().getErrorCodeName() : null);
                            error.setErrorDetail(errorResult.getErrorDetail());
                            error.setTimestamp(errorResult.getTimestamp());
                            error.setNotified(errorResult.getNotified());
                            error.setMessageInErrorId(errorResult.getMessageInErrorId());
                            error.setErrorSignalMessageId(errorResult.getErrorSignalMessageId());
                            if(errorResult.getMshRole() != null) {
                                error.setMshRole(errorResult.getMshRole().name());
                            }
                            return error;
                        })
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
    
    /**
     * Determine content status for an attachment payload.
     * Returns "AVAILABLE" if content is present, "MISSING" otherwise.
     * 
     * Note: This is a simplified implementation for now.
     * Future enhancement: access PartInfo entity to check:
     * - binaryData != null → AVAILABLE (DATABASE mode)
     * - fileName with FILE_SYSTEM_SPI → check file existence
     * - Custom SPI → delegate to SPI for status check
     */
    private String determineContentStatus(Submission.Payload payload) {
        try {
            // Check if DataHandler has content available
            if (payload.getPayloadDatahandler() != null) {
                // Try to access the content to verify it's actually available
                // If DataHandler exists, assume content is available
                return "AVAILABLE";
            }
            // No DataHandler means content is missing
            return "MISSING";
        } catch (Exception e) {
            LOG.warn("Error checking content status for payload [{}]: {}", 
                    payload.getContentId(), e.getMessage());
            return "MISSING";
        }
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
                    List<Attachment> attachments = partInfos.stream()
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
    private Attachment convertPartInfoToAttachment(PartInfo partInfo) {
        Attachment attachment = new Attachment();
        attachment.setContentId(partInfo.getHref());
        attachment.setMimeType(partInfo.getMime());
        attachment.setInBody(partInfo.isInBody());
        
        // Determine content status based on PartInfo
        String status = determineContentStatus(partInfo);
        attachment.setContentStatus(status);
        
        return attachment;
    }

    /**
     * Determine content status from PartInfo entity.
     * Returns "AVAILABLE" if content is present, "MISSING" otherwise.
     */
    private String determineContentStatus(PartInfo partInfo) {
        try {
            // Check if binary data exists (DATABASE mode)
            if (partInfo.getBinaryData() != null && partInfo.getBinaryData().length > 0) {
                return "AVAILABLE";
            }
            
            // Check if file exists (FILE_SYSTEM mode)
            if (partInfo.getFileName() != null && !partInfo.getFileName().isEmpty()) {
                // File exists in file system
                // TODO: Could add actual file existence check here
                return "AVAILABLE";
            }
            
            // No content available
            return "MISSING";
        } catch (Exception e) {
            LOG.warn("Error checking content status for PartInfo [{}]: {}", 
                    partInfo.getHref(), e.getMessage());
            return "MISSING";
        }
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

