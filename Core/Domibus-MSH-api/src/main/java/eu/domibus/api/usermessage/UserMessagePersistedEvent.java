package eu.domibus.api.usermessage;

/**
 * This event is generated when an incoming user message is saved and caught after the transaction commits.
 * It is not caught when the transaction is rolled back, for instance for a duplicate message.
 *
 * @author maierga
 * @since 5.2.2
 */
public class UserMessagePersistedEvent {

    protected String messageId;

    protected String mshRole;

    protected long entityId;

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getMshRole() {
        return mshRole;
    }

    public void setMshRole(String mshRole) {
        this.mshRole = mshRole;
    }

    public long getEntityId() {
        return entityId;
    }

    public void setEntityId(long entityId) {
        this.entityId = entityId;
    }
}
