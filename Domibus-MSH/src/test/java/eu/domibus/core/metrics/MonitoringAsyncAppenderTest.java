package eu.domibus.core.metrics;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AsyncAppenderBase;
import mockit.Mock;
import mockit.MockUp;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * @author Ionut Breaz
 * @since 5.1.11
 */
public class MonitoringAsyncAppenderTest {

    /**
     * Testable subclass that overrides the methods inherited from AsyncAppender
     * to control branch conditions without needing a started Logback appender.
     */
    private static class TestableMonitoringAsyncAppender extends MonitoringAsyncAppender {

        private int testRemainingCapacity = 256;
        private boolean testDiscardable = false;

        public void setTestRemainingCapacity(int testRemainingCapacity) {
            this.testRemainingCapacity = testRemainingCapacity;
        }

        public void setTestDiscardable(boolean testDiscardable) {
            this.testDiscardable = testDiscardable;
        }

        @Override
        public int getRemainingCapacity() {
            return testRemainingCapacity;
        }

        @Override
        protected boolean isDiscardable(ILoggingEvent event) {
            return testDiscardable;
        }
    }

    @Before
    public void setUp() {
        // Suppress AsyncAppenderBase.append() to avoid needing a started appender with a blocking queue
        new MockUp<AsyncAppenderBase<ILoggingEvent>>() {
            @Mock
            protected void append(ILoggingEvent event) {
                // no-op
            }
        };
    }

    @Test
    public void testInitialCountersAreZero() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();

        Assert.assertEquals(0, appender.getTotalAppendedCount());
        Assert.assertEquals(0, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 1 – Normal event: remaining capacity is above the discarding threshold,
     * so no drop or blocking occurs.
     */
    @Test
    public void testAppend_normalEvent() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(100);
        appender.setDiscardingThreshold(20);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(0, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 2 – Soft drop: remaining capacity is below the discarding threshold
     * and the event is discardable => Logback silently discards it.
     */
    @Test
    public void testAppend_softDropped() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);
        appender.setTestDiscardable(true);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(1, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 3 – Below discarding threshold but NOT discardable: the event is not
     * eligible for soft drop, and the queue is not full, so no drop counter is incremented.
     */
    @Test
    public void testAppend_softDropped_notDiscardable() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);
        appender.setTestDiscardable(false);
        appender.setNeverBlock(false);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(0, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 4 – Hard drop: queue is full (remaining capacity = 0) and neverBlock = true,
     * so Logback drops the event without blocking the caller.
     */
    @Test
    public void testAppend_hardDropped() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(true);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(0, appender.getSoftDroppedCount());
        Assert.assertEquals(1, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 5 – Blocking on queue full: queue is full (remaining capacity = 0) and
     * neverBlock = false, so the caller thread blocks until space is available.
     */
    @Test
    public void testAppend_blockingOnQueueFull() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(false);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(0, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(1, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 6 – Soft drop takes priority over hard drop: when the queue is full but
     * the event is also discardable (capacity < threshold), the soft drop branch
     * fires first, matching Logback's own discard-before-offer ordering.
     */
    @Test
    public void testAppend_softDropTakesPriorityOverHardDrop() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(20);
        appender.setTestDiscardable(true);
        appender.setNeverBlock(true);

        appender.append(null);

        Assert.assertEquals(1, appender.getTotalAppendedCount());
        Assert.assertEquals(1, appender.getSoftDroppedCount());
        Assert.assertEquals(0, appender.getHardDroppedCount());
        Assert.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 7 – Multiple events: counters accumulate correctly across different event types.
     */
    @Test
    public void testAppend_multipleEvents_countersAccumulate() {
        TestableMonitoringAsyncAppender appender = new TestableMonitoringAsyncAppender();

        // Event 1 – normal (capacity=100, threshold=20)
        appender.setTestRemainingCapacity(100);
        appender.setDiscardingThreshold(20);
        appender.setTestDiscardable(false);
        appender.append(null);

        // Event 2 – soft drop (capacity=5 < threshold=20, discardable=true)
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);
        appender.setTestDiscardable(true);
        appender.append(null);

        // Event 3 – hard drop (capacity=0, neverBlock=true)
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(true);
        appender.append(null);

        // Event 4 – blocking (capacity=0, neverBlock=false)
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(false);
        appender.append(null);

        Assert.assertEquals(4, appender.getTotalAppendedCount());
        Assert.assertEquals(1, appender.getSoftDroppedCount());
        Assert.assertEquals(1, appender.getHardDroppedCount());
        Assert.assertEquals(1, appender.getBlockingOnQueueFullCount());
    }
}
