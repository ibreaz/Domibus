package eu.domibus.ext.services;

import eu.domibus.ext.domain.ErrorResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.ErrorLogExtException;

import java.util.List;
import java.util.Map;

/**
 * Service for querying error log information - plugin interface.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface ErrorLogExtService {

    /**
     * Get errors for a message by its entity ID.
     *
     * @param messageEntityId the message entity ID
     * @return list of errors for the message
     * @throws AuthenticationExtException if authentication fails
     * @throws ErrorLogExtException if error occurs
     */
    List<ErrorResultDTO> getErrorsOfMessage(Long messageEntityId)
            throws AuthenticationExtException, ErrorLogExtException;

        /**
         * Get all errors relevant for a message by its entity ID.
         * Includes direct errors and correlated errors linked via the original message identifier.
         * The returned list is ordered by business relevance.
         *
         * @param messageEntityId the message entity ID
         * @return ordered list of all relevant errors for the message
         * @throws AuthenticationExtException if authentication fails
         * @throws ErrorLogExtException if error occurs
         */
        List<ErrorResultDTO> getAllErrorsOfMessage(Long messageEntityId)
            throws AuthenticationExtException, ErrorLogExtException;

    /**
     * Get errors for multiple messages in a single batch query.
     *
     * @param messageEntityIds list of message entity IDs
     * @return map of message entity ID to list of error results
     * @throws AuthenticationExtException if authentication fails
     * @throws ErrorLogExtException if error occurs
     */
    Map<Long, List<ErrorResultDTO>> getErrorsForMessages(List<Long> messageEntityIds)
            throws AuthenticationExtException, ErrorLogExtException;

}
