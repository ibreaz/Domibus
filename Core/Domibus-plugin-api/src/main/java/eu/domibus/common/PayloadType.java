package eu.domibus.common;

/**
 * Authoritative payload acquisition mode for plugin-facing contracts.
 * <p>
 * This enum defines where payload bytes come from and which acquisition path is executed
 * before a message can be considered submission-ready.
 * It is emitted in plugin events such as {@link PayloadSubmittedEvent} and {@link PayloadProcessedEvent}
 * to allow deterministic downstream handling.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public enum PayloadType {
    /**
     * Payload bytes are provided inline with the message request (in-band).
     * Content is immediately available for validation and no asynchronous acquisition step is required.
     */
    INLINE,

    /**
     * Payload metadata is created first, then bytes are uploaded in a separate call.
     * Typical flow: message is created with pending payload(s), then completed through explicit upload endpoint(s).
     */
    MANUAL_UPLOAD,

    /**
     * Payload bytes are resolved from an external reference (for example file:// or http(s)://).
     * Acquisition is asynchronous and may transition through in-progress or failed processing states.
     */
    REFERENCE
}
