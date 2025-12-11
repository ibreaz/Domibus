package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.model.MessageType;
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

import java.util.HashMap;
import java.util.List;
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
    
    private static final int DEFAULT_MESSAGES_SEARCH_INTERVAL_IN_MINUTES = 60;

    public MessageLogServiceDelegate(MessagesLogService messagesLogService,
                                      MessageLogExtMapper messageLogExtMapper,
                                      DateUtil dateUtil,
                                      AuthUtils authUtils,
                                      MessageRetrieverExtService messageRetrieverExtService) {
        this.messagesLogService = messagesLogService;
        this.messageLogExtMapper = messageLogExtMapper;
        this.dateUtil = dateUtil;
        this.authUtils = authUtils;
        this.messageRetrieverExtService = messageRetrieverExtService;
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
            if (Boolean.TRUE.equals(filter.getApplyDefaultFilters()) && 
                filter.getReceivedFrom() == null && filter.getReceivedTo() == null) {
                applyDefaultTimeFilter(filters);
            }

            // Query messages using cursor-based pagination
            MessageType messageType = parseMessageType(filter.getMessageType());
            Long cursorEntityId = filter.getCursorEntityId();
            Long cursorBeforeEntityId = filter.getCursorBeforeEntityId();
            int pageSize = filter.getPageSize();
            List<String> fields = filter.getFields();
            boolean ascending = filter.getAsc() != null ? filter.getAsc() : true;

            List<MessageLogInfo> messageLogInfos;
            if (cursorBeforeEntityId != null) {
                // Backward pagination: entityId < cursorBefore
                messageLogInfos = messagesLogService.findMessagesBeforeForApi(
                        messageType, cursorBeforeEntityId, pageSize, filters, fields
                );
            } else if (cursorEntityId != null) {
                // Forward pagination: entityId > cursor
                messageLogInfos = messagesLogService.findMessagesForApi(
                        messageType, cursorEntityId, pageSize, filters, fields
                );
            } else {
                // No cursor - first page
                messageLogInfos = messagesLogService.findMessagesForApi(
                        messageType, (Long) null, pageSize, filters, fields
                );
            }

            long count = messagesLogService.countMessages(messageType, filters);

            // Convert to DTOs
            List<MessageLogDTO> messageLogs = messageLogInfos.stream()
                    .map(messageLogExtMapper::toMessageLogDTO)
                    .collect(Collectors.toList());

            // Lazy load attachments and errors if requested in fields
            if (fields != null && !fields.isEmpty()) {
                boolean loadAttachments = fields.contains("payload_info");
                boolean loadErrors = fields.contains("failed") || fields.contains("restored");
                
                if (loadAttachments || loadErrors) {
                    for (MessageLogDTO log : messageLogs) {
                        if (loadAttachments) {
                            enrichWithAttachments(log);
                        }
                        if (loadErrors) {
                            enrichWithErrors(log);
                        }
                    }
                }
            }

            MessageLogResultDTO result = new MessageLogResultDTO();
            result.setMessageLogEntries(messageLogs);
            result.setCount(count);
            result.setPage(filter.getPage());
            result.setPageSize(filter.getPageSize());

            LOG.debug("Found [{}] messages matching filter", count);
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
                boolean loadErrors = fields.contains("failed") || fields.contains("restored");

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
    private void applyDefaultTimeFilter(HashMap<String, Object> filters) {
        java.util.Date now = new java.util.Date();
        java.util.Date fromDate = dateUtil.getDateMinutesAgo(DEFAULT_MESSAGES_SEARCH_INTERVAL_IN_MINUTES);
        filters.put("receivedFrom", fromDate);
        filters.put("receivedTo", now);
        LOG.debug("Applied default time filter: from [{}] to [{}]", fromDate, now);
    }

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
                            error.setErrorCode(errorResult.getErrorCode() != null ? 
                                    errorResult.getErrorCode().getErrorCodeName() : null);
                            error.setErrorDetail(errorResult.getErrorDetail());
                            error.setTimestamp(errorResult.getTimestamp());
                            error.setNotified(errorResult.getNotified());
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
}
