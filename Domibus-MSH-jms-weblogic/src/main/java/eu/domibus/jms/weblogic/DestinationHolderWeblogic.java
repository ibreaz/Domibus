package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.JMSDestinationHolder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.jndi.JndiObjectTargetSource;

import javax.jms.Destination;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
public class DestinationHolderWeblogic<T extends Destination> implements JMSDestinationHolder<T> {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DestinationHolderWeblogic.class);

    String jndiName;

    private T queue;

    private final JndiObjectTargetSource targetSource;

    public DestinationHolderWeblogic(String jndiName, Class<T> tClass) {
        this.jndiName = jndiName;
        this.targetSource = getJndiObjectTargetSource(jndiName, tClass);
    }

    @Override
    public synchronized T getQueue() {
        if (queue == null) {
            LOG.info("queue named [{}]==null", jndiName);
            queue = (T) targetSource.getTarget();
            LOG.info("targeted queue named [{}]==[{}]", jndiName, queue);
        }
        return queue;
    }

    private JndiObjectTargetSource getJndiObjectTargetSource(String jndiName, Class<T> tClass) {
        JndiObjectTargetSource jndiTargetSource = new JndiObjectTargetSource();
        jndiTargetSource.setJndiName(jndiName);
        jndiTargetSource.setExpectedType(tClass);
        jndiTargetSource.setLookupOnStartup(false);
        return jndiTargetSource;
    }
}
