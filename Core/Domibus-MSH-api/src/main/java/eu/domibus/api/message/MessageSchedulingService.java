package eu.domibus.api.message;

/**
 * Scheduling operations for user messages that depend on payload readiness.
 * Placed in the API module to allow extensions/delegates to schedule directly
 * without creating circular dependencies through core services.
 *
 * @since 5.2
 */
public interface MessageSchedulingService {

    /**
     * Check if all payloads for a message have content and schedule sending if so.
     * If all payloads have content and the message is in CREATED status, it transitions
     * the message to SEND_ENQUEUED (for push) or READY_TO_PULL (for pull) and schedules
     * the message for sending.
     *
     * This is a pure executor - it doesn't check autoSend policy. The caller (supervisor or API)
     * is responsible for deciding whether to invoke this method.
     *
     * @param messageEntityId The internal Domibus message entity ID
     * @return true if the message was scheduled for sending, false if payloads are still missing
     */
    boolean scheduleIfAllPayloadsReady(Long messageEntityId);
}
