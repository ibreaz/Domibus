package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.JMSQueueHolder;
import org.apache.activemq.command.ActiveMQQueue;

import javax.jms.Queue;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
public class QueueHolderActiveMQ implements JMSQueueHolder {

    private final Queue queue;

    public QueueHolderActiveMQ(String name) {
        this.queue = new ActiveMQQueue(name);
    }

    public QueueHolderActiveMQ(Queue queue) {
        this.queue = queue;
    }

    @Override
    public Queue getQueue() {
        return queue;
    }
}
