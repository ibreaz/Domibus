package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.JMSQueueHolder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.jndi.JndiObjectTargetSource;

import javax.jms.Queue;

import static eu.domibus.jms.spi.InternalJMSConstants.EARCHIVE_QUEUE;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */

public class QueueHolderWeblogic implements JMSQueueHolder {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(QueueHolderWeblogic.class);

    private Queue queue = null;

    private final JndiObjectTargetSource targetSource;

    public QueueHolderWeblogic(String jndiName) {
        this.targetSource = getJndiObjectTargetSource(jndiName);
    }

    @Override
    public synchronized Queue getQueue() {
        LOG.info("queue named [{}]==null", EARCHIVE_QUEUE);
        if (queue == null) {
            queue = (Queue) targetSource.getTarget();
            LOG.info("targeted queue named [{}]==[{}]", EARCHIVE_QUEUE, queue);
        }
        return queue;
    }

    private JndiObjectTargetSource getJndiObjectTargetSource(String jndiName) {
        JndiObjectTargetSource jndiTargetSource = new JndiObjectTargetSource();
        jndiTargetSource.setJndiName(jndiName);
        jndiTargetSource.setExpectedType(Queue.class);
        jndiTargetSource.setLookupOnStartup(false);
        return jndiTargetSource;
    }
}
