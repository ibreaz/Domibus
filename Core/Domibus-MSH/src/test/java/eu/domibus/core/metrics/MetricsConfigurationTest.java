package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class MetricsConfigurationTest {

    @InjectMocks
    MetricsConfiguration metricsConfiguration;


    @Test
    public void metricRegistry(final @Mock DomibusPropertyProvider domibusPropertyProvider,
            final @Mock JMSManager jmsManager, final @Mock AuthUtils authUtils,
            final @Mock DomibusTaskExecutor domainTaskExecutor,
            final @Mock MetricRegistry metricRegistry) {

        when(metricsConfiguration.createMetricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor)).thenReturn(metricRegistry);

        //tested method
        metricsConfiguration.metricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor);
        verify(metricsConfiguration).addMetricsToLogs(domibusPropertyProvider, metricRegistry);
    }

    @Test
    public void createMetricRegistry(final @Mock MetricRegistry metricRegistry,
            final @Mock DomibusPropertyProvider domibusPropertyProvider,
            final @Mock JMSManager jmsManager,
            final @Mock AuthUtils authUtils,
            final @Mock DomibusTaskExecutor domainTaskExecutor) {
        new MetricRegistry();
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_MEMORY)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_GC)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_CACHED_THREADS)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_JMX_REPORTER_ENABLE)).thenReturn(true);

        //tested method
        metricsConfiguration.createMetricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor);
        String name;
        InOrder inOrder = inOrder(metricRegistry);
        inOrder.verify(metricRegistry).register(name = any(), any());
        Assertions.assertEquals("memory", name);
        inOrder.verify(metricRegistry).register(name = any(), any());
        Assertions.assertEquals("gc", name);
        inOrder.verify(metricRegistry).register(name = any(), any());
        Assertions.assertEquals("threads", name);


    }
}
