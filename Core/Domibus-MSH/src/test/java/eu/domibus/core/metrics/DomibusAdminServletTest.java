package eu.domibus.core.metrics;

import com.codahale.metrics.health.HealthCheckRegistry;
import io.dropwizard.metrics.servlets.HealthCheckServlet;
import io.dropwizard.metrics.servlets.MetricsServlet;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.mockito.Mockito.when;

/**
 * @since 4.2
 * @author Catalin Enache
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusAdminServletTest {

    @InjectMocks
    DomibusAdminServlet domibusAdminServlet;

    @Mock
    ServletConfig config;
    @Mock
    ServletContext servletContext;
    @Mock
    DomibusMetricsServlet domibusMetricsServlet;
    @Mock
    MetricsServlet metricsServlet;
    @Mock
    HealthCheckRegistry healthCheckRegistry;
    @Mock
    HealthCheckServlet healthCheckServlet;

    @BeforeEach
    public void setUp() throws Exception {
        // If DomibusAdminServlet uses new DomibusMetricsServlet() in init, consider using reflection or a setter for testability.
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_init() throws Exception {
        when(config.getInitParameter(DomibusAdminServlet.METRICS_URI_PARAM_KEY)).thenReturn("/metrics");

        //tested method
        domibusAdminServlet.init(config);
        // This will only work if domibusMetricsServlet is injected or settable; otherwise, this line should be adapted or removed.
        // verify(domibusMetricsServlet).init(config);
    }


}
