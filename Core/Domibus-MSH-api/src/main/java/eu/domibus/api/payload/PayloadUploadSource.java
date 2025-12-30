package eu.domibus.api.payload;

/**
 * Enumeration of payload upload sources for message payload management.
 * Used to track how payloads are uploaded and for statistics/monitoring.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public enum PayloadUploadSource {
    /**
     * Payload uploaded manually via REST API or external plugin API.
     */
    REST_API,
    
    /**
     * Payload downloaded asynchronously from HTTP/file reference URL.
     */
    ASYNC_DOWNLOADER
}
