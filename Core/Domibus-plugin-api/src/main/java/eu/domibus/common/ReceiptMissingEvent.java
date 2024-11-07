package eu.domibus.common;

import org.apache.commons.lang3.builder.ToStringBuilder;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

/**
 *  This event is used to transfer information of the missing receipt, from the core to the plugins implementing PUSH methods.
 *
 * @author François Gautier
 * @since 5.2
 */
public class ReceiptMissingEvent implements Serializable, MessageEvent {

    protected String messageId;
    protected Map<String, String> properties = new HashMap<>(); //NOSONAR
    protected long messageEntityId;

    public ReceiptMissingEvent() {}  //needed by jackson deserializer

    public ReceiptMissingEvent(String messageId) {
        this.messageId = messageId;
    }

    public ReceiptMissingEvent(long messageEntityId, String messageId, Map<String, String> properties) {
        this.messageEntityId = messageEntityId;
        this.messageId = messageId;
        this.properties = properties;
    }

    @Override
    public Long getMessageEntityId() {
        return messageEntityId;
    }

    public void setMessageEntityId(long messageEntityId) {
        this.messageEntityId = messageEntityId;
    }

    @Override
    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    @Override
    public void addProperty(String key, String value) {
        properties.put(key, value);
    }

    @Override
    public Map<String, String> getProps() {
        return properties;
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("messageEntityId", messageEntityId)
                .append("messageId", messageId)
                .append("properties", properties)
                .toString();
    }
}
