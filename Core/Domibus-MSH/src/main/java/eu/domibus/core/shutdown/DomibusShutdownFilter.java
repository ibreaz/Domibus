package eu.domibus.core.shutdown;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.DomibusStoppingException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.GenericFilterBean;

import java.io.IOException;

/**
 * Rejects new HTTP requests as soon as Tomcat starts stopping.
 * Requests that passed admission have the configured grace period to finish.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component("domibusShutdownFilter")
public class DomibusShutdownFilter extends GenericFilterBean {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusShutdownFilter.class);

    private final DomibusShutdownService domibusShutdownService;

    public DomibusShutdownFilter(DomibusShutdownService domibusShutdownService) {
        this.domibusShutdownService = domibusShutdownService;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        try {
            domibusShutdownService.checkSubmissionAllowed();
        } catch (DomibusStoppingException ex) {
            LOG.trace("Rejecting HTTP request with status 503 because Domibus is stopping");
            HttpServletResponse httpResponse = (HttpServletResponse) response;
            httpResponse.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ex.getMessage());
            return;
        }
        chain.doFilter(request, response);
    }
}
