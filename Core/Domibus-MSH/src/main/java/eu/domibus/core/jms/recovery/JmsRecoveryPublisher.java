package eu.domibus.core.jms.recovery;

import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Publishes JMS without database writes
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class JmsRecoveryPublisher {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryPublisher.class);

    private final JMSManagerImpl jmsManagerImpl;

    public JmsRecoveryPublisher(JMSManagerImpl jmsManagerImpl) {
        this.jmsManagerImpl = jmsManagerImpl;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Timer(clazz = JmsRecoveryPublisher.class, value = "publishRecoveredMessages")
    @Counter(clazz = JmsRecoveryPublisher.class, value = "publishRecoveredMessages")
    public void publishRecoveredMessages(List<JmsMessageSnapshot> jmsMessageSnapshotList) {
        LOG.debug("Publishing [{}] recovered JMS messages with their configured JMS senders", jmsMessageSnapshotList.size());
        for (JmsMessageSnapshot jmsMessageSnapshot : jmsMessageSnapshotList) {
            jmsManagerImpl.sendRecoveredMessage(jmsMessageSnapshot);
        }
        LOG.debug("Submitted [{}] recovered JMS messages; awaiting synchronized JMS transaction completion", jmsMessageSnapshotList.size());
    }
}
