package eu.domibus.common;

/**
 * Identifies the type of payload operation being performed.
 * Used in {@link PayloadSubmittedEvent} and {@link PayloadProcessedEvent} to help
 * plugins distinguish between different payload processing flows.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public enum PayloadType {
    /**
    * Payload content provided together with the message submission (inline/in-band).
    * Encoding/transport representation depends on the submitting plugin/protocol.
    * Content is immediately available, no asynchronous acquisition step is needed.
     */
    INLINE,

    /**
     * Payload content uploaded manually via separate API call after message creation.
     * Used when message created with MISSING attachments that are uploaded later.
     */
    MANUAL_UPLOAD,

    /**
     * Payload content referenced by file path/URL, downloaded asynchronously.
     * Used when message submitted with file references instead of inline content.
     */
    FILE_REFERENCE
}
