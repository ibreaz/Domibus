package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.JMSTopicHolder;
import org.apache.activemq.command.ActiveMQTopic;

import javax.jms.Topic;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
public class TopicHolderActiveMQ implements JMSTopicHolder {

    private final Topic topic;

    public TopicHolderActiveMQ(String name) {
        this.topic = new ActiveMQTopic(name);
    }

    public TopicHolderActiveMQ(Topic topic) {
        this.topic = topic;
    }

    @Override
    public Topic getQueue() {
        return topic;
    }
}
