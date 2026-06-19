package eu.domibus.core.logging;

import ch.qos.logback.core.hook.DefaultShutdownHook;
import eu.domibus.core.metrics.MonitoringAsyncAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Custom shutdown hook that extends the default logback {@link DefaultShutdownHook} to provide
 * enhanced visibility into the JVM shutdown process.
 *
 * @author Ionut Breaz
 * @since 5.1.11
 */
public class DomibusShutdownHook extends DefaultShutdownHook {

    private static final Logger LOG = LoggerFactory.getLogger(DomibusShutdownHook.class);

    @Override
    public void run() {
        long delay = getDelay().getMilliseconds();
        LOG.info("WLDestroy - Domibus shutdown hook triggered. Stopping LoggerContext [{}] with delay [{}] ms...", context.getName(), delay);

        MonitoringAsyncAppender monitoringAsyncAppender = MonitoringAsyncAppender.findOnRootLogger();
        if (monitoringAsyncAppender == null) {
            LOG.debug("No MonitoringAsyncAppender found on the root logger; async appender statistics will not be logged.");
        } else {
            monitoringAsyncAppender.logStatistics(true);
        }

        super.run();

        if (monitoringAsyncAppender != null) {
            monitoringAsyncAppender.logStatistics(false);
        }

        // LOG cannot be used here since LoggerContext stopped
        System.out.println("WLDestroy - Domibus shutdown hook completed. LoggerContext stopped.");
    }
}
