package eu.domibus.core.message;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.model.MessageType;
import eu.domibus.web.rest.ro.MessageLogResultRO;

import java.util.List;
import java.util.Map;

/**
 * Internal-facing service for web/UI message log queries.
 * @author Federico Martini
 * @since 3.2
 */
public interface MessagesLogInternalService {

    /**
     * Count messages matching the given filters (web/internal use).
     */
    long countMessages(MessageType messageType, Map<String, Object> filters);

    /**
     * Find message log info for CSV export via web/internal usage.
     */
    List<MessageLogInfo> findAllInfoCSV(MessageType messageType, int max, String orderByColumn, boolean asc, Map<String, Object> filters, List<String> fields);

    /**
     * Count and find paged message log entries for the web layer.
     */
    MessageLogResultRO countAndFindPaged(MessageType messageType, int from, int max, String orderByColumn, boolean asc,
                                         Map<String, Object> filters, List<String> fields);

    List<Long> findMessageEntityIds(MessageType messageType, Map<String, Object> filters, int max);
}
