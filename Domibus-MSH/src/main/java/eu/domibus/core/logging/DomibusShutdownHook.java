package eu.domibus.core.logging;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.hook.DefaultShutdownHook;
import eu.domibus.core.metrics.MonitoringAsyncAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Custom shutdown hook that extends the default logback {@link DefaultShutdownHook} to provide
 * enhanced visibility into the JVM shutdown process.
 * <p>
 * During shutdown, this hook:
 * <ul>
 *   <li>Logs the start and completion of the LoggerContext stop sequence</li>
 *   <li>Reports {@link MonitoringAsyncAppender} queue statistics (before and after stopping)
 *       to help diagnose lost or dropped log events during shutdown</li>
 * </ul>
 * <p>
 * The hook is registered via the logback configuration ({@code <shutdownHook>} element).
 *
 * @since 5.1.11
 */
public class DomibusShutdownHook extends DefaultShutdownHook {

    private static final Logger LOG = LoggerFactory.getLogger(DomibusShutdownHook.class);

    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss,SSS");

    @Override
    public void run() {
        long delay = getDelay().getMilliseconds();
        LOG.info("WLDestroy - Domibus shutdown hook triggered. Stopping LoggerContext [{}] with delay [{}] ms...", context.getName(), delay);

        MonitoringAsyncAppender monitoringAsyncAppender = getMonitoringAsyncAppender();
        logAsyncAppenderStatistics(monitoringAsyncAppender);

        super.run();

        logAsyncAppenderStatistics(monitoringAsyncAppender);

        // LOG cannot be used here since LoggerContext stopped
        System.out.println(DATE_FORMAT.format(new Date()) + " WLDestroy - Domibus shutdown hook completed. LoggerContext stopped.");
    }

    private static void logAsyncAppenderStatistics(MonitoringAsyncAppender monitoringAsyncAppender) {
        if (monitoringAsyncAppender != null) {
            // the LOG is not always available here
            System.out.println(DATE_FORMAT.format(new Date()) + " WLDestroy - AsyncAppender [" + monitoringAsyncAppender.getName() + "] statistics: " +
                    "queueSize=[" + monitoringAsyncAppender.getNumberOfElementsInQueue() + "], " +
                    "remainingCapacity=[" + monitoringAsyncAppender.getRemainingCapacity() + "], " +
                    "totalAppended=[" + monitoringAsyncAppender.getTotalAppendedCount() + "], " +
                    "softDropped=[" + monitoringAsyncAppender.getSoftDroppedCount() + "], " +
                    "hardDropped=[" + monitoringAsyncAppender.getHardDroppedCount() + "], " +
                    "blockingOnQueueFull=[" + monitoringAsyncAppender.getBlockingOnQueueFullCount() + "]");
        }
    }

    private MonitoringAsyncAppender getMonitoringAsyncAppender() {
        try {
            LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
            ch.qos.logback.core.Appender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                    context.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME).getAppender("ASYNC-FILE");
            if (appender instanceof MonitoringAsyncAppender) {
                return (MonitoringAsyncAppender) appender;
            }
            LOG.debug("ASYNC-FILE appender not found or is not a MonitoringAsyncAppender; async appender statistics will not be logged.");
        } catch (Exception e) {
            LOG.debug("Could not retrieve MonitoringAsyncAppender; async appender statistics will not be logged.", e);
        }
        return null;
    }
}
