package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.JMSQueueFactory;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jndi.JndiObjectTargetSource;
import org.springframework.stereotype.Component;

import javax.jms.Queue;

import static eu.domibus.jms.spi.InternalJMSConstants.EARCHIVE_QUEUE;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
@Component
@Qualifier(EARCHIVE_QUEUE + "Factory")
public class EArchiveQueueFactoryWeblogic implements JMSQueueFactory {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(EArchiveQueueFactoryWeblogic.class);

    private Queue queue = null;

    private final JndiObjectTargetSource targetSource;

    public EArchiveQueueFactoryWeblogic(@Qualifier(EARCHIVE_QUEUE) JndiObjectTargetSource targetSource) {
        this.targetSource = targetSource;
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
}
