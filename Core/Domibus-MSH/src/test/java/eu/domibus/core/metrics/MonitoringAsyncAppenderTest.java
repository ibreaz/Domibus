package eu.domibus.core.metrics;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.helpers.NOPAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Ionut Breaz
 * @since 5.1.11
 */
public class MonitoringAsyncAppenderTest {

    /**
     * Testable subclass that overrides the methods inherited from AsyncAppender
     * to control remaining capacity easier
     */
    private static class TestableMonitoringAsyncAppender extends MonitoringAsyncAppender {
        private int testRemainingCapacity = 256;

        public void setTestRemainingCapacity(int testRemainingCapacity) {
            this.testRemainingCapacity = testRemainingCapacity;
        }

        @Override
        public int getRemainingCapacity() {
            return testRemainingCapacity;
        }
    }

    private LoggerContext loggerContext;

    @BeforeEach
    public void setUp() {
        loggerContext = new LoggerContext();
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
    }

    @AfterEach
    public void tearDown() {
        loggerContext.stop();
    }

    /**
     * Creates a logging event with the given level.
     * Note: ERROR and WARN levels are non-discardable, the rest are discardable.
     */
    private ILoggingEvent createEvent(Level level) {
        Logger logger = loggerContext.getLogger("test");
        LoggingEvent event = new LoggingEvent("test", logger, level, "test message", null, null);
        return event;
    }

    private TestableMonitoringAsyncAppender createStartedAppender() {
        TestableMonitoringAsyncAppender monitoringAsyncAppender = new TestableMonitoringAsyncAppender();
        monitoringAsyncAppender.setContext(loggerContext);
        monitoringAsyncAppender.setName("test-async");

        Appender<ILoggingEvent> nopAppender = new NOPAppender<>();
        nopAppender.setContext(loggerContext);
        nopAppender.start();
        monitoringAsyncAppender.addAppender(nopAppender);

        monitoringAsyncAppender.start();
        return monitoringAsyncAppender;
    }

    @Test
    public void testInitialCountersAreZero() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();

        Assertions.assertEquals(0, appender.getTotalAppendedCount());
        Assertions.assertEquals(0, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 1 – Normal event: remaining capacity is above the discarding threshold,
     * so no drop or blocking occurs.
     */
    @Test
    public void testAppend_normalEvent() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(100);
        appender.setDiscardingThreshold(20);

        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(0, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 2 – Soft drop: remaining capacity is below the discarding threshold
     * and the event is discardable => Logback silently discards it.
     */
    @Test
    public void testAppend_softDropped() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);

        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(1, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 3 – Below discarding threshold but NOT discardable: the event is not
     * eligible for soft drop, and the queue is not full, so no drop counter is incremented.
     */
    @Test
    public void testAppend_softDropped_notDiscardable() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);
        appender.setNeverBlock(false);

        appender.append(createEvent(Level.ERROR));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(0, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 4 – Hard drop: queue is full (remaining capacity = 0) and neverBlock = true,
     * so Logback drops the event without blocking the caller.
     */
    @Test
    public void testAppend_hardDropped() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(true);

        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(0, appender.getSoftDroppedCount());
        Assertions.assertEquals(1, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 5 – Blocking on queue full: queue is full (remaining capacity = 0) and
     * neverBlock = false, so the caller thread blocks until space is available.
     */
    @Test
    public void testAppend_blockingOnQueueFull() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(false);

        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(0, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(1, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 6 – Soft drop takes priority over hard drop: when the queue is full but
     * the event is also discardable (capacity < threshold), the soft drop branch
     * fires first, matching Logback's own discard-before-offer ordering.
     */
    @Test
    public void testAppend_softDropTakesPriorityOverHardDrop() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(20);
        appender.setNeverBlock(true);

        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(1, appender.getTotalAppendedCount());
        Assertions.assertEquals(1, appender.getSoftDroppedCount());
        Assertions.assertEquals(0, appender.getHardDroppedCount());
        Assertions.assertEquals(0, appender.getBlockingOnQueueFullCount());
    }

    /**
     * Case 7 – Multiple events: counters accumulate correctly across different event types.
     */
    @Test
    public void testAppend_multipleEvents_countersAccumulate() {
        TestableMonitoringAsyncAppender appender = createStartedAppender();

        // Event 1 – normal (capacity=100, threshold=20)
        appender.setTestRemainingCapacity(100);
        appender.setDiscardingThreshold(20);
        appender.append(createEvent(Level.ERROR));

        // Event 2 – soft drop (capacity=5 < threshold=20, discardable=true)
        appender.setTestRemainingCapacity(5);
        appender.setDiscardingThreshold(20);
        appender.append(createEvent(Level.INFO));

        // Event 3 – hard drop (capacity=0, neverBlock=true)
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(true);
        appender.append(createEvent(Level.INFO));

        // Event 4 – blocking (capacity=0, neverBlock=false)
        appender.setTestRemainingCapacity(0);
        appender.setDiscardingThreshold(0);
        appender.setNeverBlock(false);
        appender.append(createEvent(Level.INFO));

        Assertions.assertEquals(4, appender.getTotalAppendedCount());
        Assertions.assertEquals(1, appender.getSoftDroppedCount());
        Assertions.assertEquals(1, appender.getHardDroppedCount());
        Assertions.assertEquals(1, appender.getBlockingOnQueueFullCount());
    }
}
