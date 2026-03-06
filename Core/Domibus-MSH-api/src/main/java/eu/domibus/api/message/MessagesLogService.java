package eu.domibus.api.message;

import eu.domibus.api.model.MessageType;

import java.util.List;
import java.util.Map;

/**
 * Service for querying message log information.
 * <p>
 * This interface is intended to be used by Plugins to retrieve message log details.
 * It is distinct from the internal services used by the Domibus Admin Console.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface MessagesLogService {

    /**
    * Find messages with entity ID-based cursor pagination.
    * This method is optimized for API consumption with cursor pagination support using entityId.
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorAfterEntityId the cursor value (entityId) for pagination; messages with entityId > cursorAfterEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @param orderBy field name to order results by (e.g., "entityId", "received", "sent"); null defaults to "entityId"
    * @param ascending true for ascending order, false for descending; null defaults to true.
    *                  When cursorAfterEntityId is provided, ascending must be true.
     * @return list of MessageLogInfo matching the criteria
     */
    List<MessageLogInfo> findMessages(MessageType messageType, Long cursorAfterEntityId, int pageSize, Map<String, Object> filters, List<String> fields, String orderBy, Boolean ascending);

    /**
    * Find messages with backward cursor pagination.
     * Returns messages with entityId < cursorBeforeEntityId, ordered descending (for previous page navigation).
     * 
     * @param messageType the type of messages to query (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorBeforeEntityId the cursor value (entityId) for backward pagination; messages with entityId < cursorBeforeEntityId will be returned
     * @param pageSize maximum number of results to return
     * @param filters filter criteria as key-value pairs (e.g., mshRole, processingType, status)
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @param orderBy field name to order results by (e.g., "entityId", "received", "sent"); null defaults to "entityId"
    * @param ascending true for ascending order, false for descending; null defaults to false for backward pagination.
    *                  When cursorBeforeEntityId is provided, ascending must be false.
     * @return list of MessageLogInfo matching the criteria
     */
    List<MessageLogInfo> findMessagesBefore(MessageType messageType, Long cursorBeforeEntityId, int pageSize, Map<String, Object> filters, List<String> fields, String orderBy, Boolean ascending);

    /**
     * Get a single message by entity ID.
     * 
     * @param messageEntityId the entity ID of the message to retrieve
     * @param fields list of specific fields to retrieve; null to retrieve all fields
     * @return MessageLogInfo for the specified entity ID, or null if not found
     */
    MessageLogInfo getMessageByEntityId(Long messageEntityId, List<String> fields);

}
