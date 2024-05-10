package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.InternalJMSConstants;
import eu.domibus.jms.spi.JMSQueueHolder;
import org.apache.activemq.command.ActiveMQQueue;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import javax.jms.Queue;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
@Component
@Qualifier(InternalJMSConstants.EARCHIVE_NOTIFICATION_QUEUE)
public class QueueHolderActiveMQ implements JMSQueueHolder {

    private final Queue queue;

    public QueueHolderActiveMQ(String name) {
        this.queue = new ActiveMQQueue(name);
    }

    @Override
    public Queue getQueue() {
        return queue;
    }
}
