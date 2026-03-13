package eu.domibus.api.message;

import eu.domibus.api.model.PayloadType;

/**
 * Orchestrator service for payload upload and message scheduling.
 * Coordinates between data persistence and business policy decisions.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface PayloadUploadOrchestratorService {

    /**
     * Uploads a payload and triggers scheduling if auto-send is enabled.
        * Upload is performed outside any active transaction.
        * Scheduling is triggered afterwards and may run in its own transaction boundary.
     *
     * @param messageEntityId the message entity ID
     * @param contentId the content ID (cid:xxx)
     * @param content the payload input stream
     * @param mimeType the MIME type
     * @param payloadType the type of payload operation (MANUAL_UPLOAD or FILE_REFERENCE)
     */
    void storePayloadAndScheduleIfReady(Long messageEntityId, String contentId, java.io.InputStream content, String mimeType, PayloadType payloadType);
}
