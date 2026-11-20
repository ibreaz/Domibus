package eu.domibus.core.spring;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.util.StatusPrinter;
import eu.domibus.core.util.WarningUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * @author Ionut Breaz
 * @since 5.1.5
 */

public class ShutdownUtils {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ShutdownUtils.class);

    public static void shutdownDomibus(ApplicationContext applicationContext) {
        try {
            if (applicationContext instanceof ConfigurableApplicationContext) {
                LOG.warn("Stopping the applicationContext");
                ((ConfigurableApplicationContext)applicationContext).close();
            }
        } catch (Exception ex) {
            LOG.error("Could not close application context", ex);
        }
        shutdownLogger();
        // logger is stopped, so we use the old way
        System.err.println("Calling System.exit(1)");
        System.exit(1);
    }

    public static void shutdownLogger() {
        try {
            LOG.warn(WarningUtil.warnOutput("Stopping Domibus logging."));
            LOG.info("Stop ch.qos.logback.classic.LoggerContext");
            LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();

            Thread shutdownHook = (Thread) loggerContext.getObject("SHUTDOWN_HOOK");
            if (shutdownHook != null) {
                LOG.info("Explicitly running the logback shutdown hook [{}]", shutdownHook.getClass().getName());
                // Use run() instead of start() to execute synchronously in the current thread
                shutdownHook.run();
            } else {
                // Safe to call stop() directly as a fallback; it performs the same cleanup as the shutdown hook
                loggerContext.stop();
            }

        } catch (Exception ex) {
            // logger is stopping, so we cannot use it to log the exception
            ex.printStackTrace();
        }
    }

    /**
     * Stops Logback last during coordinated Tomcat shutdown, using each appender's configured flush timeout.
     * The caller bounds the overall wait; Tomcat logging configurations must not register independent hooks.
     */
    public static void shutdownLoggerContext() {
        try {
            ILoggerFactory loggerFactory = LoggerFactory.getILoggerFactory();
            if (loggerFactory instanceof LoggerContext) {
                LoggerContext loggerContext = (LoggerContext) loggerFactory;
                long shutdownStartedMillis = System.currentTimeMillis();
                try {
                    loggerContext.stop();
                } finally {
                    StatusPrinter.printInCaseOfErrorsOrWarnings(loggerContext, shutdownStartedMillis);
                }
                // Completion means stop() returned; Logback warnings may still report unflushed events.
                System.out.println("Domibus logging shutdown completed.");
            }
        } catch (RuntimeException ex) {
            // Logging may already be stopped or blocked; preserve the diagnostic on Tomcat's console.
            ex.printStackTrace();
            throw ex;
        }
    }
}
