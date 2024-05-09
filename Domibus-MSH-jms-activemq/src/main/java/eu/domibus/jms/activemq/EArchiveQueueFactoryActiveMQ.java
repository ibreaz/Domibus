package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.JMSQueueFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import javax.jms.Queue;

import static eu.domibus.jms.spi.InternalJMSConstants.EARCHIVE_QUEUE;

/**
 *
 *
 * @author Ion Perpegel
 * @since 5.0.9
 */
@Component
@Qualifier(EARCHIVE_QUEUE + "Factory")
public class EArchiveQueueFactoryActiveMQ implements JMSQueueFactory {

    private final Queue queue;

    public EArchiveQueueFactoryActiveMQ(@Qualifier(EARCHIVE_QUEUE) Queue queue) {
        this.queue = queue;
    }

    @Override
    public synchronized Queue getQueue() {
        return queue;
    }
}
