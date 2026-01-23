package eu.domibus.api.error;

import java.util.List;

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

}
