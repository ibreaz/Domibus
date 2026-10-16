package eu.domibus.core.ebms3.sender;

import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;

import java.util.EnumSet;
import java.util.Set;

/**
 * Defines the contract for sending AS4 messages depending on the message type: UserMessage, MessageFragment or SourceMessage
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
public interface MessageSender {

    void sendMessage(final UserMessage userMessage, final UserMessageLog userMessageLog);

    default Set<MessageStatus> getAllowedStatusesForSending() {
        return EnumSet.of(MessageStatus.SEND_ENQUEUED, MessageStatus.WAITING_FOR_RETRY);
    }

}
