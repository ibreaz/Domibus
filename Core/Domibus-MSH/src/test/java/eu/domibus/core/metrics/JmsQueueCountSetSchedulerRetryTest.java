package eu.domibus.core.metrics;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.codahale.metrics.Gauge;
import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Collections;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_METRICS_MONITOR_JMS_QUEUES;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JmsQueueCountSetSchedulerRetryTest {

    private final MetricRegistry registry = new MetricRegistry();
    private final JMSQueuesCountSet queues = mock(JMSQueuesCountSet.class);
    private final DomibusPropertyProvider properties = mock(DomibusPropertyProvider.class);
    private final JmsQueueCountSetScheduler scheduler = spy(new JmsQueueCountSetScheduler(registry, queues, properties,
            mock(DomibusShutdownService.class)));
    private final Timer timer = mock(Timer.class);

    @BeforeEach
    void enableMonitoring() {
        when(properties.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES)).thenReturn(true);
    }

    private TimerTask scheduleRegistration() {
        doReturn(timer).when(scheduler).createTimer();
        scheduler.initialize();
        ArgumentCaptor<TimerTask> task = ArgumentCaptor.forClass(TimerTask.class);
        verify(timer).schedule(task.capture(), eq(20L), eq(1000L));
        return task.getValue();
    }

    @Test
    void registersAfterDiscoveryRecoversAndCancelsTheOwningTimer() {
        when(queues.isNodeReady()).thenReturn(true);
        when(queues.getMetrics()).thenThrow(new IllegalStateException("AdminServer unavailable"))
                .thenReturn(Collections.singletonMap("queueA", (Gauge<Long>) () -> 3L));
        TimerTask task = scheduleRegistration();

        task.run();
        assertTrue(registry.getNames().isEmpty());
        verify(timer, never()).cancel();

        task.run();
        assertEquals(Collections.singleton("jmsQueues.queueA"), registry.getNames());
        assertEquals(3L, registry.getGauges().get("jmsQueues.queueA").getValue());
        scheduler.shutdown();
        scheduler.initialize();
        verify(timer).cancel();
        verify(scheduler).createTimer();
    }

    @Test
    void logsEveryTickAtDebugAndWarnsOnTheFirstAndEverySixtiethFailure() {
        when(queues.isNodeReady()).thenThrow(new IllegalStateException("AdminServer unavailable"));
        TimerTask task = scheduleRegistration();
        Logger logger = (Logger) LoggerFactory.getLogger(JmsQueueCountSetScheduler.class);
        Level previousLevel = logger.getLevel();
        boolean previousAdditivity = logger.isAdditive();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            logger.setLevel(Level.DEBUG);
            logger.setAdditive(false);
            for (int attempt = 1; attempt <= 121; attempt++) {
                appender.list.clear();
                task.run();
                boolean expectWarning = attempt == 1 || attempt % 60 == 0;
                assertEquals(expectWarning ? 2 : 1, appender.list.size(), "attempt " + attempt);
                assertEquals(Level.DEBUG, appender.list.get(0).getLevel());
                if (expectWarning) {
                    ILoggingEvent warning = appender.list.get(1);
                    assertEquals(Level.WARN, warning.getLevel());
                    assertEquals("AdminServer unavailable", warning.getThrowableProxy().getMessage());
                }
            }
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            logger.setAdditive(previousAdditivity);
            appender.stop();
        }
        verify(timer, never()).cancel();
    }

    @Test
    void skipsTheTimerWhenMonitoringIsDisabled() {
        when(properties.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES)).thenReturn(false);
        scheduler.initialize();
        verify(scheduler, never()).createTimer();
        verifyNoInteractions(queues);
    }

    @Test
    void usesOneTimerWhileTheNodeIsUnreadyAndStopsForAlreadyRegisteredGauges() {
        when(queues.isNodeReady()).thenReturn(false);
        TimerTask task = scheduleRegistration();
        scheduler.initialize();
        task.run();
        verify(timer, never()).cancel();
        verify(scheduler).createTimer();
        verify(queues, never()).getMetrics();

        registry.register("jmsQueues.queueA", (Gauge<Long>) () -> 3L);
        task.run();
        verify(queues).isNodeReady();
        verify(timer).cancel();
    }

    @Test
    void releasesTheNamedDaemonTimerWhenSpringStopsWhileWaitingForQueues() throws Exception {
        CompletableFuture<Thread> firstAttempt = new CompletableFuture<>();
        when(queues.isNodeReady()).thenAnswer(invocation -> {
            firstAttempt.complete(Thread.currentThread());
            return false;
        });
        try {
            Thread thread;
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
                context.registerBean(JmsQueueCountSetScheduler.class, () -> scheduler);
                context.refresh();
                scheduler.initialize();
                thread = firstAttempt.get(5, TimeUnit.SECONDS);
            }
            assertEquals("domibus-jms-metrics-init", thread.getName());
            assertTrue(thread.isDaemon());
            thread.join(5000);
            assertFalse(thread.isAlive());
        } finally {
            // Release the timer even if a lifecycle assertion fails.
            scheduler.shutdown();
        }
    }
}
