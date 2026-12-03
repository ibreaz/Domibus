package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.shutdown.DomibusShutdownService;
import jakarta.annotation.PreDestroy;
import org.apache.commons.lang3.BooleanUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Timer;
import java.util.TimerTask;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_METRICS_MONITOR_JMS_QUEUES;

/**
 * Scheduler class checking that the queues are properly initiated in cluster environment before adding them to the metrics.
 *
 * @author Thomas Dussart
 * @since 4.2.12
 */
public class JmsQueueCountSetScheduler {

    protected static final Logger LOG = LoggerFactory.getLogger(JmsQueueCountSetScheduler.class);

    public static final String JMS_QUEUES = "jmsQueues";

    public static final int DELAY = 20;

    public static final int PERIOD = 1000;

    private MetricRegistry metricRegistry;

    private JMSQueuesCountSet jmsQueuesCountSet;

    private DomibusPropertyProvider domibusPropertyProvider;

    private final DomibusShutdownService domibusShutdownService;

    private Timer timer;

    private volatile boolean stopped;

    public JmsQueueCountSetScheduler(MetricRegistry metricRegistry, JMSQueuesCountSet jmsQueuesCountSet,
                                     DomibusPropertyProvider domibusPropertyProvider, DomibusShutdownService domibusShutdownService) {
        this.metricRegistry = metricRegistry;
        this.jmsQueuesCountSet = jmsQueuesCountSet;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domibusShutdownService = domibusShutdownService;
    }

    protected boolean registerQueues() {
        Boolean monitorJMSQueues = domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES);
        if (BooleanUtils.isFalse(monitorJMSQueues)) {
            LOG.info("Metrics monitoring on queue is disabled.");
            return true;
        }
        if (isQueueMetricsRegistered()) {
            LOG.debug("Queue metrics with key prefix:[{}] already registered on server", JMS_QUEUES);
            return true;
        }
        if (jmsQueuesCountSet.isNodeReady()) {
            LOG.debug("Registering Queue metrics with key:[{}] on node server", JMS_QUEUES);
            metricRegistry.register(JMS_QUEUES, jmsQueuesCountSet);
            return true;
        }
        return false;
    }

    protected boolean isQueueMetricsRegistered() {
        return metricRegistry.getMetrics().keySet().stream().anyMatch(keyName -> keyName.startsWith(JMS_QUEUES));
    }

    public synchronized void initialize() {
        if (domibusShutdownService.isStopping()) {
            LOG.debug("Skipping JMS queue metrics initialization because application shutdown has started");
            return;
        }
        if (stopped || timer != null) {
            return;
        }
        LOG.info("Initializing JMS queue count scheduler");

        Boolean monitorJMSQueues = domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES);
        if(BooleanUtils.isFalse(monitorJMSQueues)){
            LOG.info("Metrics monitoring on queue is disabled.");
            return;
        }
        LOG.info("Context initialized.");
        this.timer = createTimer();

        timer.schedule(new TimerTask() {
            private long failedAttempts;

            @Override
            public void run() {
                if (domibusShutdownService.isStopping()) {
                    LOG.debug("Stopping JMS queue metrics initialization because application shutdown has started");
                    shutdown();
                    return;
                }
                if (stopped) {
                    LOG.debug("Skipping JMS queue metrics registration tick because the scheduler is already stopped.");
                    return;
                }
                LOG.debug("Execute timer to register queues metrics gauge.");
                boolean registered;
                try {
                    registered = registerQueues();
                } catch (RuntimeException e) {
                    failedAttempts++;
                    if (failedAttempts == 1 || failedAttempts % 60 == 0) {
                        LOG.warn("Failed to register JMS queue metrics (failed attempt [{}]). Will retry.", failedAttempts, e);
                    }
                    return;
                }
                if (registered) {
                    LOG.info("Queues metrics gauge registered. Canceling timer");
                    // Cancel the owner too: cancelling only this task leaves the Timer thread waiting.
                    shutdown();
                }
            }
        }, DELAY, PERIOD);

        LOG.info("Finished initializing JMS queue count scheduler");
    }

    Timer createTimer() {
        // Metrics initialization must not keep the JVM alive while a provider is unavailable.
        return new Timer("domibus-jms-metrics-init", true);
    }

    /** Releases the timer after registration or application shutdown, including when the broker never became ready. */
    @PreDestroy
    public synchronized void shutdown() {
        stopped = true;
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
    }

}
