package eu.domibus.api.model;

/**
 * Represents payload content processing lifecycle state.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public enum PayloadProcessingState {
    /**
     * Processing was not started yet.
     */
    NOT_STARTED,

    /**
     * Processing is in progress.
     */
    IN_PROGRESS,

    /**
     * Processing completed successfully.
     */
    COMPLETED,

    /**
     * Processing failed.
     */
    FAILED
}
