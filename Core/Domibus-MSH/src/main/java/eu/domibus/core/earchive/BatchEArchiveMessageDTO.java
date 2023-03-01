package eu.domibus.core.earchive;

/**
 * @author Ion Perpegel
 * @since 5.1
 */
public class BatchEArchiveMessageDTO {

    String messageId;

    String mshRole;

    public BatchEArchiveMessageDTO(String messageId, String mshRole) {
        this.messageId = messageId;
        this.mshRole = mshRole;
    }

    public String getMessageId() {
        return messageId;
    }

    public String getMshRole() {
        return mshRole;
    }

    @Override
    public String toString() {
        return "BatchEArchiveMessageDTO{" +
                "messageId='" + messageId + '\'' +
                ", mshRole='" + mshRole + '\'' +
                '}';
    }
}
