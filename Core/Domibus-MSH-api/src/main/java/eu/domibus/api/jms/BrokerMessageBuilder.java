package eu.domibus.api.jms;

import java.util.Date;
import java.util.Map;

/**
 * Builder for {@link BrokerMessage}.
 *
 * @author Cosmin Baciu
 * @since 3.2
 */
public class BrokerMessageBuilder {

    private final BrokerMessage brokerMessage;

    private BrokerMessageBuilder() {
        this.brokerMessage = new BrokerMessage();
    }

    public static BrokerMessageBuilder create() {
        return new BrokerMessageBuilder();
    }

    public BrokerMessageBuilder id(String id) {
        brokerMessage.setId(id);
        return this;
    }

    public BrokerMessageBuilder type(String type) {
        brokerMessage.setType(type);
        return this;
    }

    public BrokerMessageBuilder correlationId(String id) {
        brokerMessage.setCorrelationId(id);
        return this;
    }

    public BrokerMessageBuilder content(String content) {
        brokerMessage.setContent(content);
        return this;
    }

    public BrokerMessageBuilder timestamp(Date timestamp) {
        brokerMessage.setTimestamp(timestamp);
        return this;
    }

    public BrokerMessageBuilder priority(Integer priority) {
        brokerMessage.setPriority(priority);
        return this;
    }

    public BrokerMessageBuilder properties(Map<String, String> properties) {
        brokerMessage.setProperties(properties);
        return this;
    }

    public BrokerMessageBuilder property(String name, String value) {
        if (value != null) {
            brokerMessage.getProperties().put(name, value);
        }
        return this;
    }

    public BrokerMessage build() {
        return brokerMessage;
    }
}
