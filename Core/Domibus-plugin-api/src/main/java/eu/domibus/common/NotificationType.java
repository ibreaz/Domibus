
package eu.domibus.common;

import java.util.List;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

/**
 * The types of notifications that can be submitted to a backoffice application.
 *
 * @author Christian Koch, Stefan Mueller
 * @author Cosmin Baciu
 */
public enum NotificationType {
    /**
     * Notification sent when an incoming AS4 message has been successfully received, decrypted, and persisted.
     */
    MESSAGE_RECEIVED,

    /**
     * Notification sent when a receipt or error signal/response has been sent back to the sending MSH.
     */
    MESSAGE_RESPONSE_SENT,

    /**
     * Notification sent when a fragment of a split message (SplitAndJoin) has been received.
     */
    MESSAGE_FRAGMENT_RECEIVED,

    /**
     * Notification sent when an outgoing message failed to be delivered after all retry attempts were exhausted.
     */
    MESSAGE_SEND_FAILURE,

    /**
     * Notification sent when the sending of a message fragment (SplitAndJoin) failed.
     */
    MESSAGE_FRAGMENT_SEND_FAILURE,

    /**
     * Notification sent when the reception or processing of an incoming message failed.
     */
    MESSAGE_RECEIVED_FAILURE,

    /**
     * Notification sent when the reception of a message fragment (SplitAndJoin) failed.
     */
    MESSAGE_FRAGMENT_RECEIVED_FAILURE,

    /**
     * Notification sent when an outgoing message has been successfully delivered and acknowledged by the receiver.
     */
    MESSAGE_SEND_SUCCESS,

    /**
     * Notification sent when a message fragment (SplitAndJoin) has been successfully delivered.
     */
    MESSAGE_FRAGMENT_SEND_SUCCESS,

    /**
     * Notification sent when the status of a message changes (for example SEND_ENQUEUED to SEND_IN_PROGRESS).
     */
    MESSAGE_STATUS_CHANGE,

    /**
     * Notification sent when the status of a message fragment changes.
     */
    MESSAGE_FRAGMENT_STATUS_CHANGE,

    /**
     * Notification sent when a message has been deleted/expired from the system.
     */
    MESSAGE_DELETED,

    /**
     * Notification sent when a batch of messages has been deleted.
     */
    MESSAGE_DELETE_BATCH,

    /**
     * Notification sent when a payload has been submitted but not yet fully processed/validated.
     */
    PAYLOAD_SUBMITTED,

    /**
     * Notification sent when a payload has been successfully processed (for example uploaded and scanned).
     */
    PAYLOAD_PROCESSED,
    /**
     * Notification sent when payload processing (upload/download) fails.
     * @since 5.2
     */
    PAYLOAD_PROCESSING_FAILED;

    public static final List<NotificationType> DEFAULT_PUSH_NOTIFICATIONS = unmodifiableList(asList(
            MESSAGE_RECEIVED,
            MESSAGE_SEND_FAILURE,
            MESSAGE_RECEIVED_FAILURE,
            MESSAGE_SEND_SUCCESS,
            MESSAGE_STATUS_CHANGE,
            MESSAGE_DELETED,
            MESSAGE_DELETE_BATCH,
            PAYLOAD_SUBMITTED,
            PAYLOAD_PROCESSED,
            PAYLOAD_PROCESSING_FAILED));
}
