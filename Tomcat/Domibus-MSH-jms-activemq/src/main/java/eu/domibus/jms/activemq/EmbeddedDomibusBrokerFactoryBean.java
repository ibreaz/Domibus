package eu.domibus.jms.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.Destination;
import org.apache.activemq.command.ActiveMQDestination;
import org.apache.activemq.xbean.BrokerFactoryBean;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;

import static eu.domibus.jms.spi.InternalJMSConstants.PROP_MAX_BROWSE_SIZE;

/**
 * Manages the embedded broker lifecycle and preserves the legacy browse limit for synchronous brokers.
 * Async brokers configure the browse limit in XML policies, before acquiring the shared-store lock.
 *
 * @author Tiago Miguel
 * @author Sebastian-Ion TINCU
 * @since 3.3.2
 */
public class EmbeddedDomibusBrokerFactoryBean extends BrokerFactoryBean {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(EmbeddedDomibusBrokerFactoryBean.class);

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    private Thread startupMonitor;

    public EmbeddedDomibusBrokerFactoryBean(Resource config) {
        super(config);
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        super.afterPropertiesSet();
        BrokerService broker = getBroker();
        if (broker.isUseShutdownHook()) {
            LOGGER.warn("Embedded ActiveMQ broker [{}] has an independent JVM shutdown hook. " +
                            "Set useShutdownHook=\"false\" on the broker in custom activemq.xml: " +
                            "otherwise it can stop before Domibus finishes accepted work during Tomcat shutdown",
                    broker.getBrokerName());
        }
        if (broker.isStartAsync()) {
            // ActiveMQ records async startup exceptions instead of throwing them to Spring.
            // Release any acquired store lock on failure so another candidate can take over.
            startupMonitor = new Thread(() -> monitorStartup(broker), "domibus-activemq-startup-" + broker.getBrokerName());
            startupMonitor.setDaemon(true);
            startupMonitor.start();
        }
    }

    /**
     * Watches asynchronous startup for failures without blocking Spring/Domibus initialization.
     * ActiveMQ performs startup on its own threads; this monitor only handles failure cleanup.
     *
     * <p>In ActiveMQ 6.2.6, the asynchronous startup handlers record exceptions in
     * {@link BrokerService#getStartException()} without stopping the broker. A failure after
     * acquiring the shared-store lock (for example, a TCP connector port already in use) can
     * therefore leave a partially initialized broker holding the lock and prevent another
     * candidate from taking over. On a recorded failure, this monitor logs the cause and
     * calls {@link BrokerService#stop()} to release the broker's resources and any acquired locks.</p>
     *
     * <p>Checks every 250 milliseconds with no startup deadline: waiting for the shared-store
     * lock is normal for a standby and may last for the application's lifetime. Monitoring
     * ends when the broker starts, stops, or a failure is handled, or when {@link #destroy()}
     * interrupts the monitor. It does not monitor runtime health after successful startup.</p>
     *
     * @param broker the embedded broker whose asynchronous startup is being monitored
     */
    private void monitorStartup(BrokerService broker) {
        try {
            while (!broker.isStarted() && !broker.isStopped()) {
                Throwable failure = broker.getStartException();
                if (failure != null) {
                    LOGGER.error("Embedded ActiveMQ broker [{}] failed to start; stopping this candidate to release its store lock",
                            broker.getBrokerName(), failure);
                    broker.stop();
                    return;
                }
                Thread.sleep(250);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Embedded ActiveMQ broker [{}] startup monitor was interrupted", broker.getBrokerName(), e);
        } catch (Exception e) {
            LOGGER.error("Could not stop failed embedded ActiveMQ broker [{}]", broker.getBrokerName(), e);
        }
    }

    @Override
    public void destroy() throws Exception {
        if (startupMonitor != null) {
            startupMonitor.interrupt();
        }
        try {
            super.destroy();
        } finally {
            if (startupMonitor != null) {
                startupMonitor.join(5000);
            }
        }
    }

    @Override
    public Object getObject() throws Exception {
        BrokerService broker = getBroker();

        // A standby may still be waiting for the shared-store lock. Accessing destinations here
        // can initialise broker internals before the store is ready. Async brokers must configure
        // maxBrowsePageSize in destination policies (as the bundled activemq.xml does).
        if (broker.isStartAsync()) {
            return broker;
        }

        final int maxBrowsePageSize = NumberUtils.toInt(domibusPropertyProvider.getProperty(PROP_MAX_BROWSE_SIZE));
        if (maxBrowsePageSize <= 0) {
            return broker;
        }

        // Backward compatibility for older/custom synchronous embedded XML without the
        // maxBrowsePageSize policy reference: keep applying domibus.jms.queue.maxBrowseSize
        // to its configured destinations. The updated bundled XML already applies this value
        // through its policies; asynchronous brokers skip this legacy path above.
        ActiveMQDestination[] destinations = broker.getDestinations();
        for (ActiveMQDestination activeMQDestination : destinations) {
            final Destination destination = broker.getDestination(activeMQDestination);
            if (destination != null) {
                destination.setMaxBrowsePageSize(maxBrowsePageSize);
                LOGGER.debug("MaxBrowsePageSize was set to [{}] in [{}]", maxBrowsePageSize, activeMQDestination);
            }
        }
        return broker;
    }
}
