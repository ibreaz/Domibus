package eu.domibus.core.spring;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.metrics.DomibusAdminServlet;
import eu.domibus.core.metrics.HealthCheckServletContextListener;
import eu.domibus.core.metrics.MetricsServletContextListener;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.filter.ContextPathFilter;
import eu.domibus.web.spring.DomibusWebConfiguration;
import org.apache.cxf.transport.servlet.CXFServlet;
import org.springframework.core.annotation.Order;
import org.springframework.web.WebApplicationInitializer;
import org.springframework.web.context.request.RequestContextListener;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.filter.DelegatingFilterProxy;
import org.springframework.web.servlet.DispatcherServlet;

import jakarta.servlet.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static eu.domibus.core.security.configuration.AbstractWebSecurityConfigurerAdapter.DOMIBUS_EXTERNAL_API_PREFIX;
import static eu.domibus.core.spring.DomibusSessionInitializer.SESSION_INITIALIZER_ORDER;
import static jakarta.servlet.DispatcherType.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 * The priority should be lower (i.e. the order number higher) than that of DomibusSessionInitializer so that the Spring session filter is added to the chain first
 */
@Order(SESSION_INITIALIZER_ORDER + 1)
public class DomibusApplicationInitializer implements WebApplicationInitializer {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusApplicationInitializer.class);

    protected static final String CHARACTER_ENCODING_FILTER_NAME = "characterEncodingFilter";

    /**
     * The admin console REST API and the external REST API (their multipart and form fields).
     * Not the SOAP endpoints ({@code /services/*}): without charset in the HTTP header, they use the one declared in the XML.
     */
    protected static final List<String> CHARACTER_ENCODING_URL_PATTERNS = List.of("/rest/*", DOMIBUS_EXTERNAL_API_PREFIX + "/*");

    @Override
    public void onStartup(ServletContext servletContext) throws ServletException {
        // Disable logback's automatic LogbackServletContextListener so that Domibus
        // controls logger shutdown order via DomibusContextLoaderListener.
        // Note: this is also declared in web.xml for Weblogic/Wildfly containers.
        servletContext.setInitParameter("logbackDisableServletContainerInitializer", "true");

        DomibusApplicationInitializerHelper domibusApplicationInitializerHelper = new DomibusApplicationInitializerHelper();

        AnnotationConfigWebApplicationContext rootContext = null;
        try {
            rootContext = domibusApplicationInitializerHelper.onStartup();
        } catch (DomibusCoreException e) {
            throw new ServletException(e.getMessage(), e);
        }
        final PluginClassLoader pluginClassLoader = (PluginClassLoader) rootContext.getClassLoader();

        servletContext.addListener(new DomibusContextLoaderListener(rootContext, pluginClassLoader));
        servletContext.addListener(new RequestContextListener());

        AnnotationConfigWebApplicationContext dispatcherContext = new AnnotationConfigWebApplicationContext();
        dispatcherContext.register(DomibusWebConfiguration.class);
        ServletRegistration.Dynamic dispatcher = servletContext.addServlet("dispatcher", new DispatcherServlet(dispatcherContext));
        dispatcher.setMultipartConfig(new MultipartConfigElement(""));
        dispatcher.setLoadOnStartup(1);
        dispatcher.addMapping("/");
        dispatcherContext.setClassLoader(pluginClassLoader);

        Set<SessionTrackingMode> sessionTrackingModes = new HashSet<>();
        sessionTrackingModes.add(SessionTrackingMode.COOKIE);
        servletContext.setSessionTrackingModes(sessionTrackingModes);

        // before any filter reading the request parameters
        configureCharacterEncoding(servletContext);

        // Use the Spring shutdown filter to reject new HTTP requests with 503 when Tomcat starts stopping.
        // This includes /services/msh probes so load balancers can stop routing traffic to this node.
        FilterRegistration.Dynamic shutdownFilter = servletContext.addFilter("domibusShutdownFilter", DelegatingFilterProxy.class);
        // Check only incoming requests; internal forwards and error dispatches of accepted work must continue.
        EnumSet<DispatcherType> shutdownDispatcherTypes = EnumSet.of(REQUEST);
        shutdownFilter.addMappingForUrlPatterns(shutdownDispatcherTypes, false, "/*");

        FilterRegistration.Dynamic contextPathFilter = servletContext.addFilter("contextPathFilter", ContextPathFilter.class);
        contextPathFilter.addMappingForUrlPatterns(null, false, "/*");

        FilterRegistration.Dynamic springSecurityFilterChain = servletContext.addFilter("springSecurityFilterChain", DelegatingFilterProxy.class);
        springSecurityFilterChain.addMappingForUrlPatterns(null, false, "/*");

        ServletRegistration.Dynamic cxfServlet = servletContext.addServlet("CXF", CXFServlet.class);
        cxfServlet.setLoadOnStartup(1);
        cxfServlet.addMapping("/services/*");

        Map<String, String> initParams = new HashMap<>();
        initParams.put("hide-service-list-page", "true");
        cxfServlet.setInitParameters(initParams);

        configureMetrics(servletContext);
    }

    protected void configureCharacterEncoding(ServletContext servletContext) {
        CharacterEncodingFilter characterEncodingFilter = new CharacterEncodingFilter(StandardCharsets.UTF_8.name());
        FilterRegistration.Dynamic registration = servletContext.addFilter(CHARACTER_ENCODING_FILTER_NAME, characterEncodingFilter);
        registration.addMappingForUrlPatterns(EnumSet.of(REQUEST), false, CHARACTER_ENCODING_URL_PATTERNS.toArray(new String[0]));
        LOG.info("Requests to {} without charset are decoded as UTF-8", CHARACTER_ENCODING_URL_PATTERNS);
    }

    protected void configureMetrics(ServletContext servletContext) {
        servletContext.addListener(new MetricsServletContextListener());
        servletContext.addListener(new HealthCheckServletContextListener());

        ServletRegistration.Dynamic servlet = servletContext.addServlet("metrics", DomibusAdminServlet.class);
        servlet.addMapping("/metrics/*");
    }

}
