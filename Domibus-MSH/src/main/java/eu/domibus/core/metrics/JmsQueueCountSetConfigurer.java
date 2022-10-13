package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_METRICS_MONITOR_JMS_QUEUES;

public class JmsQueueCountSetConfigurer {

    protected static final Logger LOG = LoggerFactory.getLogger(JmsQueueCountSetConfigurer.class);

    public static final String JMS_QUEUES = "jmsQueues";

    private MetricRegistry metricRegistry;

    private JMSQueuesCountSet jmsQueuesCountSet;

    private DomibusPropertyProvider domibusPropertyProvider;

    private Boolean registered = false;

    public JmsQueueCountSetConfigurer(MetricRegistry metricRegistry, JMSQueuesCountSet jmsQueuesCountSet, DomibusPropertyProvider domibusPropertyProvider) {
        this.metricRegistry = metricRegistry;
        this.jmsQueuesCountSet = jmsQueuesCountSet;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    @Scheduled(fixedDelay = 30000)
    public void registerQueues() {
        Boolean monitorJMSQueues = domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES);
        if (monitorJMSQueues) {
            if (metricRegistry.getMetrics().containsKey(JMS_QUEUES)) {
                LOG.debug("Queue metrics registered on server");
                return;
            }
            if (jmsQueuesCountSet.isNodeReady()) {
                metricRegistry.register(JMS_QUEUES, jmsQueuesCountSet);
            }
        }
    }
}
