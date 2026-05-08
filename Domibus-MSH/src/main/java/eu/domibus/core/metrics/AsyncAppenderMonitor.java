package eu.domibus.core.metrics;

import ch.qos.logback.classic.LoggerContext;
import org.slf4j.LoggerFactory;

public class AsyncAppenderMonitor implements AsyncAppenderMonitorMBean {

    private final MonitoringAsyncAppender appender;

    public AsyncAppenderMonitor(String appenderName) {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        this.appender = (MonitoringAsyncAppender)
                context.getLogger("ROOT").getAppender(appenderName);

        if (this.appender == null) {
            throw new IllegalStateException("Appender not found: " + appenderName);
        }
    }

    @Override
    public int getQueueSize() {
        return appender.getNumberOfElementsInQueue();
    }

    @Override
    public int getQueueCapacity() {
        return appender.getQueueSize();
    }

    @Override
    public int getRemainingCapacity() {
        return appender.getRemainingCapacity();
    }

    @Override
    public long getTotalAppendedCount() {
        return appender.getTotalAppendedCount();
    }

    @Override
    public long getSoftDroppedCount() {
        return appender.getSoftDroppedCount();
    }

    @Override
    public long getHardDroppedCount() {
        return appender.getHardDroppedCount();
    }

    @Override
    public long getBlockingOnQueueFullCount() {
        return appender.getBlockingOnQueueFullCount();
    }
}