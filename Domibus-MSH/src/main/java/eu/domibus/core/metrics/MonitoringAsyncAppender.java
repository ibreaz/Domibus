package eu.domibus.core.metrics;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Async appender that tracks logging metrics: total appended, soft/hard dropped, and blocking events.
 *
 * @author Stefan Lacatusu
 * @since 5.1.11
 */

public class MonitoringAsyncAppender extends AsyncAppender {

    private final AtomicLong totalAppended = new AtomicLong(0);
    private final AtomicLong softDropped = new AtomicLong(0);
    private final AtomicLong hardDropped = new AtomicLong(0);
    private final AtomicLong blockingOnQueueFull = new AtomicLong(0);

    @Override
    protected void append(ILoggingEvent eventObject) {
        totalAppended.incrementAndGet();

        int remainingCapacity = getRemainingCapacity();

        // Detect soft drop: Logback's AsyncAppenderBase.append() will discard this event
        if (remainingCapacity < getDiscardingThreshold() && isDiscardable(eventObject)) {
            softDropped.incrementAndGet();
        }
        // Detect hard drop: queue full + neverBlock=true
        else if (isNeverBlock() && remainingCapacity == 0) {
            hardDropped.incrementAndGet();
        }
        // Detect caller blocking: queue full + neverBlock=false
        else if (!isNeverBlock() && remainingCapacity == 0) {
            blockingOnQueueFull.incrementAndGet();
        }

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
}