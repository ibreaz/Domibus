package eu.domibus.ext.services;

import eu.domibus.common.MSHRole;
import eu.domibus.common.PayloadType;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.exceptions.PayloadExtException;

import java.io.InputStream;

/**
 * Responsible for operations related with user message payloads.
 *
 * @author Cosmin Baciu
 * @since 5.0
 */
public interface PayloadExtService {

    /**
     * Validates the payload eg using an antivirus service if configured
     *
     * @param inputStream The payload's inputstream
     * @param mimeType    The payloads's mime type
     */
    void validatePayload(InputStream inputStream, String mimeType) throws PayloadExtException;

    PartInfoDTO getPayload(Long messageEntityId, String cid) throws PayloadExtException;

    PartInfoDTO getPayload(String messageId, MSHRole role, String cid) throws PayloadExtException;

    /**
     * Store payload content for an existing PartInfo.
     * Used for deferred payload upload when message was created with empty attachments.
     *
     * @param messageEntityId The internal Domibus message entity ID
     * @param cid             The content ID (href) of the attachment
     * @param content         The payload content as byte array
     * @param mimeType        The MIME type of the payload
     * @param payloadType     The type of payload operation (MANUAL_UPLOAD or FILE_REFERENCE)
     * @throws PayloadExtException if the payload cannot be stored
     * @since 5.2
     */
    void storePayloadContent(Long messageEntityId, String cid, byte[] content, String mimeType, PayloadType payloadType) throws PayloadExtException;

    /**
     * Check if all payloads for a message are ready and schedule sending if so.
     * This method is called after each payload content is stored or after a referenced
     * payload (file://, http://) is downloaded.
     * 
     * If all payloads have content and the message is in CREATED status, it transitions
     * the message to SEND_ENQUEUED (for push) or READY_TO_PULL (for pull) and schedules
     * the message for sending.
     *
     * @param messageEntityId The internal Domibus message entity ID
     * @return true if the message was scheduled for sending, false if payloads are still missing
     * @throws PayloadExtException if the check fails
     * @since 5.2
     */
    boolean scheduleIfAllPayloadsReady(Long messageEntityId) throws PayloadExtException;
}
