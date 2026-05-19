package eu.domibus.api.error;

import java.util.List;
import java.util.Map;

/**
 * Service for querying error log information.
 * Internal Domibus API contract used by core modules and delegates.
 *
 * @author Ion Perpegel
 * @since 5.2.1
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
     * Get all errors relevant for a message by its entity ID.
     * Includes direct errors and correlated errors linked via the original message identifier.
     * The returned list is ordered by business relevance.
     *
     * @param messageEntityId the message entity ID
     * @return ordered list of all relevant errors for the message
     */
    List<ErrorLogInfo> getAllErrorsOfMessage(Long messageEntityId);

    /**
     * Get error information for multiple messages in a single batch query.
     *
     * @param messageEntityIds list of message entity IDs
     * @return map of message entity ID to list of error information
     */
    Map<Long, List<ErrorLogInfo>> getErrorsForMessages(List<Long> messageEntityIds);

}
