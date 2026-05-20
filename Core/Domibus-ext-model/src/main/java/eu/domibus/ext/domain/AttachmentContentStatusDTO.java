package eu.domibus.ext.domain;

/**
 * Legacy compatibility attachment content status exposed by ext DTO contracts.
 */
public enum AttachmentContentStatusDTO {
    AVAILABLE,
    MISSING,
    UPLOADING,
    DOWNLOADING,
    DOWNLOAD_FAILED,
    UPLOAD_FAILED
}
