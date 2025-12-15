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
 * @since 5.2
 */
public interface ErrorLogExtService {

    /**
     * Get errors for a message by its message ID.
     *
     * @param messageId the message ID
     * @return list of errors for the message
     * @throws AuthenticationExtException if authentication fails
     * @throws ErrorLogExtException if error occurs
     */
    List<ErrorResultDTO> getErrors(String messageId) 
            throws AuthenticationExtException, ErrorLogExtException;

    /**
     * Get errors for a message by its entity ID.
     *
     * @param messageEntityId the message entity ID
     * @return list of errors for the message
     * @throws AuthenticationExtException if authentication fails
     * @throws ErrorLogExtException if error occurs
     */
    List<ErrorResultDTO> getErrorsForMessage(Long messageEntityId)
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
