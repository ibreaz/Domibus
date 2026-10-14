package eu.domibus.core.jms.recovery;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.jms.spi.InternalJmsMessage;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable snapshot of a text or map message; persisted JSON must remain backward compatible.
 * destination preserves the original String destination argument, or the physical name of a captured Queue.
 * destinationBean takes precedence over destination when a configured Queue was captured.
 * An absent jmsOperationsBeanName selects the default sender, including for previously persisted snapshots.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record JmsMessageSnapshot(String destination, String destinationBean, String type, String correlationId,
                                 String content, Integer priority, Map<String, String> properties,
                                 InternalJmsMessage.MessageType messageType, String jmsOperationsBeanName) {
    public JmsMessageSnapshot {
        properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }

    public static JmsMessageSnapshot snapshot(InternalJmsMessage message, String destination, String destinationBean) {
        return snapshot(message, destination, destinationBean, null);
    }

    public static JmsMessageSnapshot snapshot(InternalJmsMessage message, String destination, String destinationBean,
                                              String jmsOperationsBeanName) {
        if (message.getMessageType() == null) {
            throw new DomibusJMSException("JMS recovery requires a message type");
        }
        return new JmsMessageSnapshot(destination, destinationBean, message.getType(),
                message.getJmsCorrelationId(), message.getContent(), message.getPriority(), message.getProperties(), message.getMessageType(),
                jmsOperationsBeanName);
    }

    public InternalJmsMessage toInternalJmsMessage() {
        if (messageType == null) {
            throw new DomibusJMSException("JMS recovery snapshot is missing its message type");
        }
        InternalJmsMessage result = new InternalJmsMessage();
        result.setMessageType(messageType);
        result.setType(type);
        result.setJmsCorrelationId(correlationId);
        result.setContent(content);
        result.setPriority(priority);
        result.setProperties(new LinkedHashMap<>(properties));
        return result;
    }
}
