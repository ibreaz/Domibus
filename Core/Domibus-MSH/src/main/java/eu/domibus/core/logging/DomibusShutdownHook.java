package eu.domibus.core.logging;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.hook.DefaultShutdownHook;
import eu.domibus.core.metrics.MonitoringAsyncAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Logback shutdown hook for WebLogic and WildFly only. Extends {@link DefaultShutdownHook}
 * to report async appender statistics around logging shutdown.
 * <p>
 * Do not register this hook in Tomcat logging configurations. Coordinated Tomcat shutdown calls
 * {@link eu.domibus.core.spring.ShutdownUtils#shutdownLoggerContext()} after application teardown.
 *
 * @author Ionut Breaz
 * @since 5.1.11
 */
public class DomibusShutdownHook extends DefaultShutdownHook {

    private static final Logger LOG = LoggerFactory.getLogger(DomibusShutdownHook.class);

    @Override
    public void run() {
        long delay = getDelay().getMilliseconds();
        LOG.info("Domibus shutdown hook triggered. Stopping LoggerContext [{}] with delay [{}] ms...", context.getName(), delay);

        List<AsyncAppender> allAsyncAppenders = findAllAsyncAppenders();
        if (allAsyncAppenders.isEmpty()) {
            LOG.debug("No AsyncAppender found; async appender statistics will not be logged.");
        } else {
            allAsyncAppenders.forEach(appender -> logAsyncAppenderStatistics(appender, true));
        }

        // stops the LoggerContext which handles stopping all appenders
        super.run();

        allAsyncAppenders.forEach(appender -> logAsyncAppenderStatistics(appender, false));

        // LOG cannot be used here since LoggerContext stopped
        System.out.println("Domibus shutdown hook completed. LoggerContext stopped.");
    }

    private List<AsyncAppender> findAllAsyncAppenders() {
        Set<AsyncAppender> result = new LinkedHashSet<>();
        LoggerContext loggerContext = (LoggerContext) context;
        for (ch.qos.logback.classic.Logger logger : loggerContext.getLoggerList()) {
            Iterator<Appender<ILoggingEvent>> it = logger.iteratorForAppenders();
            while (it.hasNext()) {
                Appender<ILoggingEvent> appender = it.next();
                if (appender instanceof AsyncAppender && appender.isStarted()) {
                    result.add((AsyncAppender) appender);
                }
            }
        }
        return new ArrayList<>(result);
    }

    private void logAsyncAppenderStatistics(AsyncAppender appender, boolean useLogger) {
        if (appender instanceof MonitoringAsyncAppender) {
            ((MonitoringAsyncAppender) appender).logStatistics(useLogger);
            return;
        }

        String message = "AsyncAppender [" + appender.getName() + "] statistics: " +
                "queueSize=[" + appender.getNumberOfElementsInQueue() + "], " +
                "remainingCapacity=[" + appender.getRemainingCapacity() + "]";
        if (useLogger) {
            LOG.info(message);
        } else {
            System.out.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss,SSS").format(new Date()) + " " + message);
        }
    }
}
