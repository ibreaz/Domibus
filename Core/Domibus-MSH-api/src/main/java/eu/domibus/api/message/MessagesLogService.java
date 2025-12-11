package eu.domibus.api.message;

import eu.domibus.api.model.MessageType;

import java.util.List;
import java.util.Map;

/**
 * Service for querying message log information.
 * 
 * @author Federico Martini
 * @author Ion Perpegel
 * @since 3.2
 */
public interface MessagesLogService {
    /**
     * Count messages matching the given filters.
     */
    long countMessages(MessageType messageType, Map<String, Object> filters);

    /**
     * Find all message log info matching the filters, for CSV export or API consumption.
     */
    List<MessageLogInfo> findAllInfoCSV(MessageType messageType, int max, String orderByColumn, boolean asc, Map<String, Object> filters, List<String> fields);

    /**
     * Find messages for REST API with cursor-based pagination.
     * This method is optimized for API consumption with cursor pagination support.
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursor the cursor value (messageId) for pagination; messages with messageId > cursor will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status, messageId)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by messageId ascending
     * @deprecated Use {@link #findMessagesForApi(MessageType, Long, int, Map, List)} with entityId cursor instead
     */
    @Deprecated
    List<MessageLogInfo> findMessagesForApi(MessageType messageType, String cursor, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
     * Find messages for REST API with entity ID-based cursor pagination.
     * This method is optimized for API consumption with cursor pagination support using entityId.
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorEntityId the cursor value (entityId) for pagination; messages with entityId > cursorEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by entityId ascending
     */
    List<MessageLogInfo> findMessagesForApi(MessageType messageType, Long cursorEntityId, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
     * Find messages for REST API with backward cursor pagination.
     * Returns messages with entityId < cursorBeforeEntityId, ordered descending (for previous page navigation).
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorBeforeEntityId the cursor value (entityId) for backward pagination; messages with entityId < cursorBeforeEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by entityId descending
     */
    List<MessageLogInfo> findMessagesBeforeForApi(MessageType messageType, Long cursorBeforeEntityId, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
     * Get a single message by entity ID.
     * 
     * @param messageEntityId the entity ID of the message to retrieve
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return MessageLogInfo for the specified entity ID, or null if not found
     */
    MessageLogInfo getMessageByEntityId(Long messageEntityId, List<String> fields);

    /**
     * Count and find paged results. Note: This method returns web-layer objects and should only be used internally.
     * For plugin/API usage, prefer findAllInfoCSV.
     * 
     * @return MessageLogResultRO from web.rest.ro package (internal use only)
     */
    Object countAndFindPaged(MessageType messageType, int from, int max, String orderByColumn, boolean asc, Map<String, Object> filters, List<String> fields);

}
