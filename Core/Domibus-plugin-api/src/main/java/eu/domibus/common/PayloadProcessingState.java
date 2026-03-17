package eu.domibus.common;

/**
 * Payload processing lifecycle states shared across plugin-facing contracts.
 */
public enum PayloadProcessingState {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
    FAILED
}
