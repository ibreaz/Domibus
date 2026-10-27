package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.util.Arrays;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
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
public class MetricsConfigurationTest {

    @InjectMocks
    MetricsConfiguration metricsConfiguration;


    @Test
    public void metricRegistry(final @Mock DomibusPropertyProvider domibusPropertyProvider,
            final @Mock JMSManager jmsManager, final @Mock AuthUtils authUtils,
            final @Mock DomibusTaskExecutor domainTaskExecutor,
            final @Mock MetricRegistry metricRegistry) {

        MetricsConfiguration spyConfiguration = spy(metricsConfiguration);
        doReturn(metricRegistry).when(spyConfiguration).createMetricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor);
        doNothing().when(spyConfiguration).addMetricsToLogs(domibusPropertyProvider, metricRegistry);

        //tested method
        spyConfiguration.metricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor);
        verify(spyConfiguration).addMetricsToLogs(domibusPropertyProvider, metricRegistry);
    }

    @Test
    public void createMetricRegistry(final @Mock MetricRegistry metricRegistry,
            final @Mock DomibusPropertyProvider domibusPropertyProvider,
            final @Mock JMSManager jmsManager,
            final @Mock AuthUtils authUtils,
            final @Mock DomibusTaskExecutor domainTaskExecutor) {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_MEMORY)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_GC)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_CACHED_THREADS)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_JMX_REPORTER_ENABLE)).thenReturn(true);

        // the method builds its own MetricRegistry, so intercept the construction
        try (MockedConstruction<MetricRegistry> constructed = mockConstruction(MetricRegistry.class)) {
            metricsConfiguration.createMetricRegistry(domibusPropertyProvider, jmsManager, authUtils, domainTaskExecutor);

            MetricRegistry created = constructed.constructed().get(0);
            ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
            verify(created, times(3)).register(nameCaptor.capture(), any());
            Assertions.assertEquals(Arrays.asList("memory", "gc", "threads"), nameCaptor.getAllValues());
        }


    }
}
