package eu.domibus.core.metrics;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;


public class MonitoringAsyncAppender extends AsyncAppender {

    protected static final Logger LOG = LoggerFactory.getLogger(MonitoringAsyncAppender.class);

    private final AtomicLong totalAppended = new AtomicLong(0);
    private final AtomicLong softDropped = new AtomicLong(0);
    private final AtomicLong hardDropped = new AtomicLong(0);
    private final AtomicLong blockingOnQueueFull = new AtomicLong(0);

    @Override
    protected void append(ILoggingEvent eventObject) {
        totalAppended.incrementAndGet();

        int remainingCapacity = getRemainingCapacity();
        // Soft drop logic (replicates Logback behavior)
        if (remainingCapacity < getDiscardingThreshold() && isDiscardable(eventObject)) {
            LOG.warn("Soft drop - discarding event {}", eventObject.getFormattedMessage());
            softDropped.incrementAndGet();
            return;
        }

        // Hard drop: queue full + neverBlock=true
        if (isNeverBlock() && getRemainingCapacity() == 0) {
            hardDropped.incrementAndGet();
            LOG.warn("Hard drop - dropping event {}", eventObject.getFormattedMessage());
            return;
        }

        // async appender queue saturation causing caller blocking: queue full + neverBlock=false
        if (!isNeverBlock() && getRemainingCapacity() == 0) {
            blockingOnQueueFull.incrementAndGet();
            LOG.warn("Blocking on queue full {}", eventObject.getFormattedMessage());
            return;
        }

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