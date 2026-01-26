package eu.domibus.api.error;

import java.util.List;
import java.util.Map;

/**
 * Service for querying error log information.
 * API-level interface accessible to plugins.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public interface ErrorLogInfoService {

    /**
     * Get error information for a message by its entity ID.
     *
     * @param messageEntityId the message entity ID
     * @return list of error information for the message
     */
    List<ErrorLogInfo> getErrorsOfMessage(Long messageEntityId);

    /**
     * Get error information for multiple messages in a single batch query.
     *
     * @param messageEntityIds list of message entity IDs
     * @return map of message entity ID to list of error information
     */
    Map<Long, List<ErrorLogInfo>> getErrorInfoForMessages(List<Long> messageEntityIds);

}
