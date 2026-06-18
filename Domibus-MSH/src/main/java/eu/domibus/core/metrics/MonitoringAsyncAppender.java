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
}