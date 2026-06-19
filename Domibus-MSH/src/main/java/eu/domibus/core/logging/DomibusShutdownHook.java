package eu.domibus.core.logging;

import ch.qos.logback.core.hook.DefaultShutdownHook;
import eu.domibus.core.metrics.MonitoringAsyncAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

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

        List<MonitoringAsyncAppender> monitoringAsyncAppenders = MonitoringAsyncAppender.findAll();
        if (monitoringAsyncAppenders.isEmpty()) {
            LOG.debug("No MonitoringAsyncAppender found; async appender statistics will not be logged.");
        } else {
            monitoringAsyncAppenders.forEach(appender -> appender.logStatistics(true));
        }

        super.run();

        monitoringAsyncAppenders.forEach(appender -> appender.logStatistics(false));

        // LOG cannot be used here since LoggerContext stopped
        System.out.println("WLDestroy - Domibus shutdown hook completed. LoggerContext stopped.");
    }
}
