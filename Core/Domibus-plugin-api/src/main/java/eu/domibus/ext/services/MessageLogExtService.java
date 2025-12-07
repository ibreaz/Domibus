package eu.domibus.ext.services;

import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.MessageMonitorExtException;

/**
 * Service for querying message logs from plugins.
 * Provides access to Domibus message log filtering functionality.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public interface MessageLogExtService {

    /**
     * Finds and retrieves message logs based on the provided filter criteria.
     * The results are paginated using cursor-based pagination and include message count.
     * User permissions are taken into account when filtering messages.
     *
     * @param filter The filter criteria for the message log query (includes cursor, page size, filters)
     * @return MessageLogResultDTO containing the filtered messages, count, and pagination info
     * @throws MessageMonitorExtException Raised in case an exception occurs while querying message logs
     * @throws AuthenticationExtException Raised in case the security is enabled and the user is not authenticated
     */
    MessageLogResultDTO findMessages(MessageLogFilterDTO filter) 
            throws AuthenticationExtException, MessageMonitorExtException;
}
