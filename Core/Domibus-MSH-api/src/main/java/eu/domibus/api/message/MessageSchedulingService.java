package eu.domibus.api.message;

import eu.domibus.api.model.UserMessage;

/**
 * Scheduling operations for user messages that depend on payload readiness.
 * Placed in the API module to allow extensions/delegates to schedule directly
 * without creating circular dependencies through core services.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface MessageSchedulingService {

    /**
     * Check if auto-send is enabled for the message and schedule if all payloads are ready.
     * This is the policy decision method - checks the explicit persisted auto-send flag and delegates
     * to scheduleIfAllPayloadsReady if enabled.
     *
     * @param userMessage The UserMessage entity (passed to avoid duplicate database queries)
     */
    void scheduleIfAutoSendEnabled(UserMessage userMessage);

    /**
     * Check if all payloads for a message have content and schedule sending if so.
     * If all payloads have content and the message is in CREATED status, it transitions
     * the message to SEND_ENQUEUED (for push) or READY_TO_PULL (for pull) and schedules
     * the message for sending.
     *
     * This is a pure executor - it doesn't check autoSend policy. The caller (supervisor or API)
     * is responsible for deciding whether to invoke this method.
     *
     * @param userMessage The UserMessage entity (passed to avoid duplicate database queries)
     * @return true if the message was scheduled for sending, false if payloads are still missing
     */
    boolean scheduleIfAllPayloadsReady(UserMessage userMessage);
}
