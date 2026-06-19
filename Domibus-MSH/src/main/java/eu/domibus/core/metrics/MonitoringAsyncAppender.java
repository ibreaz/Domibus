package eu.domibus.core.metrics;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Async appender that tracks logging metrics: total appended, soft/hard dropped, and blocking events.
 *
 * @author Stefan Lacatusu
 * @since 5.1.11
 */

public class MonitoringAsyncAppender extends AsyncAppender {

    private static final Logger LOG = LoggerFactory.getLogger(MonitoringAsyncAppender.class);

    private final AtomicLong totalAppended = new AtomicLong(0);
    private final AtomicLong softDropped = new AtomicLong(0);
    private final AtomicLong hardDropped = new AtomicLong(0);
    private final AtomicLong blockingOnQueueFull = new AtomicLong(0);

    @Override
    protected void append(ILoggingEvent eventObject) {
        totalAppended.incrementAndGet();

        int remainingCapacity = getRemainingCapacity();

        // Case 1 – Soft drop: capacity below discarding threshold and event is discardable => Logback silently discards it
        if (remainingCapacity < getDiscardingThreshold() && isDiscardable(eventObject)) {
            softDropped.incrementAndGet();
        }
        // Case 2 – Hard drop: queue is full and neverBlock=true => Logback drops the event without blocking
        else if (remainingCapacity == 0 && isNeverBlock()) {
            hardDropped.incrementAndGet();
        }
        // Case 3 – Blocking: queue is full and neverBlock=false => caller thread blocks until space is available
        else if (remainingCapacity == 0 && !isNeverBlock()) {
            blockingOnQueueFull.incrementAndGet();
        }
        // Case 4 – Normal: none of the above conditions apply => event is enqueued successfully

        // Always delegate to Logback's built-in append logic
        super.append(eventObject);
    }

    public long getTotalAppendedCount() {
        return totalAppended.get();
    }

    public long getSoftDroppedCount() {
        return softDropped.get();
    }

    public long getHardDroppedCount() {
        return hardDropped.get();
    }

    public long getBlockingOnQueueFullCount() {
        return blockingOnQueueFull.get();
    }

    public void logStatistics(boolean useLogger) {
        String message = "WLDestroy - AsyncAppender [" + getName() + "] statistics: " +
                "queueSize=[" + getNumberOfElementsInQueue() + "], " +
                "remainingCapacity=[" + getRemainingCapacity() + "], " +
                "totalAppended=[" + getTotalAppendedCount() + "], " +
                "softDropped=[" + getSoftDroppedCount() + "], " +
                "hardDropped=[" + getHardDroppedCount() + "], " +
                "blockingOnQueueFull=[" + getBlockingOnQueueFullCount() + "]";
        if (useLogger) {
            LOG.info(message);
        } else {
            System.out.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss,SSS").format(new Date()) + " " + message);
        }
    }

    public static List<MonitoringAsyncAppender> findAll() {
        List<MonitoringAsyncAppender> result = new ArrayList<>();
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        for (ch.qos.logback.classic.Logger logger : context.getLoggerList()) {
            Iterator<Appender<ILoggingEvent>> it = logger.iteratorForAppenders();
            while (it.hasNext()) {
                Appender<ILoggingEvent> appender = it.next();
                if (appender instanceof MonitoringAsyncAppender) {
                    result.add((MonitoringAsyncAppender) appender);
                }
            }
        }
        return result;
    }
}