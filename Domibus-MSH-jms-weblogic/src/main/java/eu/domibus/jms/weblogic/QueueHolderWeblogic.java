package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.JMSQueueHolder;

import javax.jms.Queue;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
public class QueueHolderWeblogic extends DestinationHolderWeblogic<Queue> implements JMSQueueHolder {

    public QueueHolderWeblogic(String jndiName) {
        super(jndiName, Queue.class);
    }

}
