package eu.domibus.core.metrics;

import com.codahale.metrics.health.HealthCheckRegistry;
import com.codahale.metrics.servlets.HealthCheckServlet;
import com.codahale.metrics.servlets.MetricsServlet;
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import javax.servlet.ServletConfig;
import javax.servlet.ServletContext;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import javax.servlet.ServletConfig;
import javax.servlet.ServletContext;

/**
 * @since 4.2
 * @author Catalin Enache
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusAdminServletTest {

    @InjectMocks
    DomibusAdminServlet domibusAdminServlet;

    @SuppressWarnings("unused")
    @Test
    @Disabled("EDELIVERY-16641")
    public void test_init(final @Mock ServletConfig config,
            final @Mock ServletContext servletContext,
            final @Mock DomibusMetricsServlet domibusMetricsServlet,
            final @Mock MetricsServlet metricsServlet,
            final @Mock HealthCheckRegistry healthCheckRegistry,
            final @Mock HealthCheckServlet healthCheckServlet) throws Exception {

        when(config.getInitParameter(DomibusAdminServlet.METRICS_URI_PARAM_KEY)).thenReturn("/metrics");

        //tested method
        domibusAdminServlet.init(config);
        verify(domibusMetricsServlet).init(config);
    }


}
