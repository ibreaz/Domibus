package eu.domibus.api.message.validation;

/**
 * Validation mode for user message payload sets.
 */
public enum PayloadValidationMode {
    /**
     * Draft validation where declared payload metadata may include placeholders without content.
     */
    DRAFT,

    /**
     * Complete validation where payload content is expected for the validated set.
     */
    COMPLETE
}
