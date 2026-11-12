package eu.domibus.core.message.pull;

/**
 * Propagates a duplicate receipt until the receiving transaction has rolled back.
 */
public class DuplicateIncomingPullReceiptException extends RuntimeException {

    private final long userMessageEntityId;
    private final String messageId;

    public DuplicateIncomingPullReceiptException(long userMessageEntityId, String messageId, RuntimeException cause) {
        super("Duplicate incoming pull receipt for message [" + messageId + "]", cause);
        this.userMessageEntityId = userMessageEntityId;
        this.messageId = messageId;
    }

    public long getUserMessageEntityId() {
        return userMessageEntityId;
    }

    public String getMessageId() {
        return messageId;
    }
}
