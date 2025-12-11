package eu.domibus.api.message;

import eu.domibus.api.model.MessageType;

import java.util.List;
import java.util.Map;

/**
 * Service for querying message log information.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public interface MessagesLogService {

    /**
     * Find messages with cursor-based pagination.
    * This method is optimized for API consumption with cursor pagination support.
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursor the cursor value (messageId) for pagination; messages with messageId > cursor will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status, messageId)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by messageId ascending
    * @deprecated Use {@link #findMessages(MessageType, Long, int, Map, List)} with entityId cursor instead
     */
    @Deprecated
    List<MessageLogInfo> findMessages(MessageType messageType, String cursor, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
    * Find messages with entity ID-based cursor pagination.
    * This method is optimized for API consumption with cursor pagination support using entityId.
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorEntityId the cursor value (entityId) for pagination; messages with entityId > cursorEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by entityId ascending
     */
    List<MessageLogInfo> findMessages(MessageType messageType, Long cursorEntityId, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
    * Find messages with backward cursor pagination.
     * Returns messages with entityId < cursorBeforeEntityId, ordered descending (for previous page navigation).
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorBeforeEntityId the cursor value (entityId) for backward pagination; messages with entityId < cursorBeforeEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return list of MessageLogInfo matching the criteria, ordered by entityId descending
     */
    List<MessageLogInfo> findMessagesBefore(MessageType messageType, Long cursorBeforeEntityId, int pageSize, Map<String, Object> filters, List<String> fields);

    /**
     * Get a single message by entity ID.
     * 
     * @param messageEntityId the entity ID of the message to retrieve
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return MessageLogInfo for the specified entity ID, or null if not found
     */
    MessageLogInfo getMessageByEntityId(Long messageEntityId, List<String> fields);

}
