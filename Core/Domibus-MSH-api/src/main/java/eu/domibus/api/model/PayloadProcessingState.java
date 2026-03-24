package eu.domibus.api.model;

/**
 * Authoritative lifecycle state of payload acquisition/processing in internal MSH/core contracts.
 * <p>
 * This state is evaluated together with {@link PayloadType} to determine if payload content is
 * ready for downstream message submission and delivery processing.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public enum PayloadProcessingState {
    /**
     * Processing has not started yet.
     * Typical reasons: waiting for manual upload, pending scheduler pickup, or not yet triggered acquisition.
     */
    NOT_STARTED,

    /**
    * Processing is currently running.
    * Payload bytes are being uploaded, downloaded, or resolved and are not yet final.
     */
    IN_PROGRESS,

    /**
    * Processing completed successfully.
    * Payload bytes were acquired and validated and are available for submission.
     */
    COMPLETED,

    /**
     * Processing failed.
     * Recovery is required (retry, replacement upload, corrected reference, or operational intervention).
     */
    FAILED
}
