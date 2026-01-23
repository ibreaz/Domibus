package eu.domibus.ext.services;

import eu.domibus.ext.domain.ErrorResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.ErrorLogExtException;

import java.util.List;

/**
 * Service for querying error log information - plugin interface.
 *
 * @author Ion Perpegel
 * @since 5.2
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

}
