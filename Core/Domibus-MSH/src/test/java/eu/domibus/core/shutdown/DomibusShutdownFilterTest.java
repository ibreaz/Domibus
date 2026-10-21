package eu.domibus.core.shutdown;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Keeps exception propagation and non-Tomcat behavior isolated from the shared Tomcat integration context.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownFilterTest {

    private final MockEnvironment mockEnvironment = new MockEnvironment()
            .withProperty("domibus.environment.server.name", "tomcat")
            .withProperty("domibus.shutdown.timeout", "120")
            .withProperty("domibus.shutdown.grace.period", "110");

    private final DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);

    private final DomibusShutdownFilter domibusShutdownFilter = new DomibusShutdownFilter(domibusShutdownService);

    private final MockHttpServletRequest mockHttpServletRequest = new MockHttpServletRequest("POST", "/services/msh");

    private final MockHttpServletResponse mockHttpServletResponse = new MockHttpServletResponse();

    @Test
    void preservesApplicationException() {
        ServletException failure = new ServletException("Request processing failed");

        ServletException actualFailure = assertThrows(ServletException.class,
                () -> domibusShutdownFilter.doFilter(mockHttpServletRequest, mockHttpServletResponse, (incoming, outgoing) -> {
                    throw failure;
                }));

        assertSame(failure, actualFailure);
    }

    @Test
    void leavesOtherApplicationServersUnchanged() throws Exception {
        MockEnvironment applicationServerEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "weblogic");
        DomibusShutdownService applicationServer = new DomibusShutdownService(applicationServerEnvironment);
        applicationServer.beginShutdown();
        AtomicBoolean handled = new AtomicBoolean();
        DomibusShutdownFilter applicationServerFilter = new DomibusShutdownFilter(applicationServer);

        applicationServerFilter.doFilter(mockHttpServletRequest, mockHttpServletResponse, (incoming, outgoing) -> {
            assertSame(mockHttpServletRequest, incoming);
            handled.set(true);
        });

        assertTrue(handled.get());
    }
}
