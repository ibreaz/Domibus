package eu.domibus.core.spring;

import eu.domibus.core.plugin.classloader.PluginClassLoader;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.context.WebApplicationContext;

import jakarta.servlet.ServletContextEvent;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @author Cosmin Baciu
 */
public class DomibusContextLoaderListener extends ContextLoaderListener {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusContextLoaderListener.class);

    protected PluginClassLoader pluginClassLoader;

    private final WebApplicationContext webApplicationContext;

    private final AtomicBoolean shutdownStarted = new AtomicBoolean();

    public DomibusContextLoaderListener(WebApplicationContext webApplicationContext, PluginClassLoader pluginClassLoader) {
        super(webApplicationContext);
        this.pluginClassLoader = pluginClassLoader;
        this.webApplicationContext = webApplicationContext;
    }

    @Override
    public void contextInitialized(ServletContextEvent servletContextEvent) {
        try {
            super.contextInitialized(servletContextEvent);
        } catch (RuntimeException | Error failure) {
            // Spring releases initialized beans, but a failed deployment does not stop the container.
            LOG.error("Domibus startup failed; the application server has not been stopped. "
                    + "On Tomcat, run shutdown.sh and wait for the JVM to exit before running startup.sh again.", failure);
            throw failure;
        }
    }

    /**
     * Handles shutdown once on every server. WebLogic and WildFly use synchronous legacy cleanup;
     * Tomcat uses coordinated shutdown with a grace period and a bounded wait when its coordinator is available.
     */
    @Override
    public void contextDestroyed(ServletContextEvent servletContextEvent) {
        if (!shutdownStarted.compareAndSet(false, true)) {
            // A repeated container callback must not enter logging while its first shutdown is flushing.
            return;
        }
        DomibusShutdownCoordinator domibusShutdownCoordinator = getShutdownCoordinator();
        if (domibusShutdownCoordinator == null || !domibusShutdownCoordinator.isEnabled()) {
            // WebLogic/WildFly path, also used as a fallback when the Tomcat coordinator is unavailable.
            LOG.debug("Using synchronous context cleanup because coordinated Tomcat shutdown is unavailable or disabled");
            closeUnmanagedContext(servletContextEvent);
            return;
        }
        // Tomcat only: stop intake and use the shared shutdown deadline for application teardown.
        domibusShutdownCoordinator.beginShutdown();
        // Bound the container's wait. After timeout Tomcat can release its classloader and resources
        // while this worker is still running, so successful background cleanup is not guaranteed.
        domibusShutdownCoordinator.runTeardownAndAwaitWithinDeadline(() -> closeManagedContext(servletContextEvent, domibusShutdownCoordinator));
    }

    private DomibusShutdownCoordinator getShutdownCoordinator() {
        if (webApplicationContext instanceof ConfigurableApplicationContext
                && !((ConfigurableApplicationContext) webApplicationContext).isActive()) {
            return null;
        }
        return webApplicationContext.getBeanProvider(DomibusShutdownCoordinator.class).getIfAvailable();
    }

    private void closeUnmanagedContext(ServletContextEvent servletContextEvent) {
        LOG.info("DomibusContextLoaderListener contextDestroyed");
        try {
            super.contextDestroyed(servletContextEvent);
        } finally {
            shutdownPluginClassLoader();
            shutdownLogging();
        }
    }

    private void closeManagedContext(ServletContextEvent servletContextEvent,
                                     DomibusShutdownCoordinator domibusShutdownCoordinator) {
        LOG.info("DomibusContextLoaderListener contextDestroyed");
        if (!domibusShutdownCoordinator.prepareShutdownWithinDeadline()) {
            // A managed provider failed to stop; retain its dependencies and logging.
            LOG.warn("Skipping Spring context, plugin classloader and logging teardown because shutdown preparation did not complete successfully; outcome [{}]",
                    domibusShutdownCoordinator.getOutcome());
            return;
        }
        try {
            super.contextDestroyed(servletContextEvent);
            closePluginClassLoader();
            domibusShutdownCoordinator.logTeardownComplete();
        } catch (Throwable failure) {
            domibusShutdownCoordinator.teardownFailed(failure);
        } finally {
            shutdownLoggingContext();
        }
    }

    protected void shutdownLogging() {
        ShutdownUtils.shutdownLogger();
    }

    /** Stops logging after application teardown; the enclosing worker supplies the overall deadline. */
    protected void shutdownLoggingContext() {
        ShutdownUtils.shutdownLoggerContext();
    }

    protected void shutdownPluginClassLoader() {
        try {
            closePluginClassLoader();
        } catch (IOException e) {
            LOG.warn("Error closing PluginClassLoader", e);
        }
    }

    protected void closePluginClassLoader() throws IOException {
        if (pluginClassLoader != null) {
            LOG.info("Closing PluginClassLoader");
            pluginClassLoader.close();
        }
    }
}
