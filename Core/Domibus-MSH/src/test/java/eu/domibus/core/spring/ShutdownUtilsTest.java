package eu.domibus.core.spring;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.status.Status;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.logging.RecordingLogAppender;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class ShutdownUtilsTest {

    @BeforeAll
    static void initializeLoggingBeforeMockingLoggerFactory() throws ClassNotFoundException {
        // Keep the utility's static logger connected to the real logging factory.
        Class.forName(ShutdownUtils.class.getName());
    }

    @Test
    void flushesAcceptedEventsUsingTheConfiguredAppenderTimeout() {
        LoggerContext context = new LoggerContext();
        RecordingLogAppender sink = new RecordingLogAppender();
        AsyncAppender asyncAppender = asyncAppender(context, sink, 2000);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(LoggerFactory.class)) {
            loggerFactory.when(LoggerFactory::getILoggerFactory).thenReturn(context);
            for (int index = 0; index < 20; index++) {
                appendEvent(context, asyncAppender, "event-" + index);
            }

            ShutdownUtils.shutdownLoggerContext();

            List<ILoggingEvent> events = sink.getEvents();
            assertEquals(20, events.size());
            assertEquals("event-19", events.get(19).getFormattedMessage());
            assertEquals(2000, asyncAppender.getMaxFlushTime());
            assertFalse(asyncAppender.isStarted());
            assertFalse(context.isStarted());
        } finally {
            context.stop();
        }
    }

    @Test
    void incompleteFlushKeepsLogbackWarningWithoutFailingShutdown() throws Exception {
        LoggerContext context = new LoggerContext();
        CountDownLatch sinkEntered = new CountDownLatch(1);
        CountDownLatch releaseSink = new CountDownLatch(1);
        CountDownLatch sinkFinished = new CountDownLatch(1);
        AppenderBase<ILoggingEvent> sink = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                sinkEntered.countDown();
                boolean interrupted = false;
                while (releaseSink.getCount() != 0) {
                    try {
                        releaseSink.await();
                    } catch (InterruptedException exception) {
                        // Model output which cannot be cancelled by interrupting the async worker.
                        interrupted = true;
                    }
                }
                sinkFinished.countDown();
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        AsyncAppender asyncAppender = asyncAppender(context, sink, 20);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(LoggerFactory.class)) {
            loggerFactory.when(LoggerFactory::getILoggerFactory).thenReturn(context);
            appendEvent(context, asyncAppender, "pending event");
            boolean sinkStarted = sinkEntered.await(2, TimeUnit.SECONDS);
            assertTrue(sinkStarted);

            assertDoesNotThrow(ShutdownUtils::shutdownLoggerContext);

            List<Status> statuses = context.getStatusManager().getCopyOfStatusList();
            boolean flushWarning = statuses.stream().anyMatch(status ->
                    status.getLevel() == Status.WARN && status.getOrigin() == asyncAppender);
            assertTrue(flushWarning, "Logback must retain its incomplete-flush diagnostic");
            assertEquals(20, asyncAppender.getMaxFlushTime());
            assertFalse(context.isStarted());
        } finally {
            releaseSink.countDown();
            boolean sinkCompleted = sinkFinished.await(2, TimeUnit.SECONDS);
            assertTrue(sinkCompleted);
            context.stop();
        }
    }

    @Test
    void contextStopFailurePropagatesToTheShutdownCoordinator() {
        LoggerContext loggerContext = spy(LoggerContext.class);
        DomibusCoreException failure = new DomibusCoreException("Cannot stop logging context");
        doThrow(failure).when(loggerContext).stop();
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(LoggerFactory.class)) {
            loggerFactory.when(LoggerFactory::getILoggerFactory).thenReturn(loggerContext);

            DomibusCoreException actual = assertThrows(DomibusCoreException.class,
                    ShutdownUtils::shutdownLoggerContext);

            assertSame(failure, actual);
        }
    }

    private AsyncAppender asyncAppender(LoggerContext context, AppenderBase<ILoggingEvent> sink, int maxFlushTime) {
        context.start();
        sink.setContext(context);
        sink.start();
        AsyncAppender asyncAppender = new AsyncAppender();
        asyncAppender.setContext(context);
        asyncAppender.setName("test-async");
        asyncAppender.setQueueSize(32);
        asyncAppender.setDiscardingThreshold(0);
        asyncAppender.setMaxFlushTime(maxFlushTime);
        asyncAppender.addAppender(sink);
        asyncAppender.start();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(asyncAppender);
        return asyncAppender;
    }

    private void appendEvent(LoggerContext context, AsyncAppender asyncAppender, String message) {
        LoggingEvent event = new LoggingEvent(getClass().getName(), context.getLogger("test"),
                Level.INFO, message, null, null);
        event.setMDCPropertyMap(Collections.emptyMap());
        asyncAppender.doAppend(event);
    }
}
