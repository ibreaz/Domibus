package eu.domibus.ext.services;

import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.MessageMonitorExtException;

import java.util.List;

/**
 * Service for querying message logs from plugins.
 * Provides access to Domibus message log filtering functionality.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface MessageLogExtService {

    /**
     * Field name for retrieving payload information (attachments).
     */
    String FIELD_PAYLOAD_INFO = "payload_info";

    /**
     * Field name for retrieving error details.
     */
    String FIELD_ERRORS = "errors";

        /**
         * Field name for retrieving message properties.
         */
        String FIELD_MESSAGE_PROPERTIES = "message_properties";

    /**
     * Field name for retrieving failed property.
     */
    String FIELD_FAILED = "failed";

    /**
     * Field name for retrieving restored property.
     */
    String FIELD_RESTORED = "restored";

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

    /**
     * Retrieves a single message log entry by its entity ID.
     * User permissions are taken into account when retrieving the message.
     *
     * @param messageEntityId The entity ID of the message to retrieve
     * @param fields List of specific fields to retrieve; null to retrieve all fields
     * @return MessageLogDTO containing the message details, or null if not found
     * @throws MessageMonitorExtException Raised in case an exception occurs while retrieving the message
     * @throws AuthenticationExtException Raised in case the security is enabled and the user is not authenticated
     */
    eu.domibus.ext.domain.messagelog.MessageLogDTO getMessage(Long messageEntityId, List<String> fields)
            throws AuthenticationExtException, MessageMonitorExtException;
}
