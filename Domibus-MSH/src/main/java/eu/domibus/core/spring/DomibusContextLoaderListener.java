package eu.domibus.core.spring;

import ch.qos.logback.classic.LoggerContext;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.context.WebApplicationContext;

import javax.servlet.ServletContextEvent;
import java.io.IOException;

/**
 * @author Cosmin Baciu
 */
public class DomibusContextLoaderListener extends ContextLoaderListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusContextLoaderListener.class);

    protected PluginClassLoader pluginClassLoader;

    public DomibusContextLoaderListener(WebApplicationContext context, PluginClassLoader pluginClassLoader) {
        super(context);
        this.pluginClassLoader = pluginClassLoader;
    }

    @Override
    public void contextInitialized(ServletContextEvent servletContextEvent) {
        super.contextInitialized(servletContextEvent);
    }

    @Override
    public void contextDestroyed(ServletContextEvent servletContextEvent) {
        System.out.println("WLDestroy - DomibusContextLoaderListener.contextDestroyed()");
        super.contextDestroyed(servletContextEvent);
        shutdownPluginClassLoader();
        shutdownLogger();
    }

    protected void shutdownLogger() {
        LOG.info("Stop ch.qos.logback.classic.LoggerContext");
        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        // Run the registered shutdown hook explicitly before stopping the context,
        // since in a web application the LogbackServletContextListener removes the JVM
        // shutdown hook during context destruction, preventing /DomibusShutdownHook.run()
        // from ever being called by the JVM.
        //
        Thread shutdownHook = (Thread) loggerContext.getObject("SHUTDOWN_HOOK");
        // The null/type check is needed because the shutdown hook may not have been registered
        if (shutdownHook instanceof Runnable) {
            LOG.info("Explicitly running the logback shutdown hook [{}]", shutdownHook.getClass().getName());
            // Use run() instead of start() to execute synchronously in the current thread
            shutdownHook.run();
        } else {
            // Safe to call stop() directly as a fallback; it performs the same cleanup as the shutdown hook
            loggerContext.stop();
        }
    }

    protected void shutdownPluginClassLoader() {
        if (pluginClassLoader == null) {
            return;
        }
        try {
            LOG.info("Closing PluginClassLoader");
            pluginClassLoader.close();
        } catch (IOException e) {
            LOG.warn("Error closing PluginClassLoader", e);
        }
    }
}
