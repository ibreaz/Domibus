package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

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

    private MetricRegistry metricRegistry;

    private JMSQueuesCountSet jmsQueuesCountSet;

    private DomibusPropertyProvider domibusPropertyProvider;

    public JmsQueueCountSetScheduler(MetricRegistry metricRegistry, JMSQueuesCountSet jmsQueuesCountSet, DomibusPropertyProvider domibusPropertyProvider) {
        this.metricRegistry = metricRegistry;
        this.jmsQueuesCountSet = jmsQueuesCountSet;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    @Scheduled(fixedDelay = 30000)
    public void registerQueues() {
        Boolean monitorJMSQueues = domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES);
        if (!monitorJMSQueues) {
            return;
        }
        if (isQueueMetricsRegistered()) {
            LOG.trace("Queue metrics with key prefix:[{}] already registered on server", JMS_QUEUES);
            return;
        }
        if (jmsQueuesCountSet.isNodeReady()) {
            LOG.debug("Registering Queue metrics with key:[{}] on node server", JMS_QUEUES);
            metricRegistry.register(JMS_QUEUES, jmsQueuesCountSet);
        }
    }

    private boolean isQueueMetricsRegistered() {
        return metricRegistry.getMetrics().keySet().stream().anyMatch(keyName -> keyName.startsWith(JMS_QUEUES));
    }

}
