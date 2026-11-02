package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Timer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_METRICS_MONITOR_JMS_QUEUES;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Uses an isolated Spring bean and real timer to verify thread release without stopping shared test services.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsQueueCountSetSchedulerTest {

    private final CountDownLatch timerStarted = new CountDownLatch(1);

    private final AtomicReference<Thread> timerThread = new AtomicReference<>();

    private AnnotationConfigApplicationContext applicationContext;

    private JMSQueuesCountSet jmsQueuesCountSet;

    private JmsQueueCountSetScheduler jmsQueueCountSetScheduler;

    private DomibusShutdownService domibusShutdownService;

    @BeforeEach
    void createMetricsScheduler() {
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES)).thenReturn(true);
        jmsQueuesCountSet = mock(JMSQueuesCountSet.class);
        MockEnvironment environment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", "120")
                .withProperty("domibus.shutdown.grace.period", "110");
        domibusShutdownService = new DomibusShutdownService(environment);
        applicationContext = new AnnotationConfigApplicationContext();
        applicationContext.registerBean(DomibusPropertyProvider.class, () -> domibusPropertyProvider);
        applicationContext.registerBean(JMSQueuesCountSet.class, () -> jmsQueuesCountSet);
        applicationContext.registerBean(MetricRegistry.class, MetricRegistry::new);
        applicationContext.registerBean(DomibusShutdownService.class, () -> domibusShutdownService);
        applicationContext.registerBean(JmsQueueCountSetScheduler.class);
        applicationContext.refresh();
        jmsQueueCountSetScheduler = applicationContext.getBean(JmsQueueCountSetScheduler.class);
    }

    @AfterEach
    void releaseOwnedResources() {
        applicationContext.close();
        // Also release the original implementation's timer when running the regression against old classes.
        Timer timer = (Timer) ReflectionTestUtils.getField(jmsQueueCountSetScheduler, "timer");
        if (timer != null) {
            timer.cancel();
        }
    }

    @Test
    void releasesTimerThreadAfterSuccessfulRegistration() throws Exception {
        Thread thread = startTimer(true);

        thread.join(3000);

        assertFalse(thread.isAlive(), "Cancelling the task alone leaves its owning timer thread alive");
    }

    @Test
    void releasesTimerThreadWhenContextClosesBeforeBrokerIsReady() throws Exception {
        Thread thread = startTimer(false);

        applicationContext.close();
        thread.join(3000);

        assertFalse(thread.isAlive(), "Spring destruction must release an initialization timer still awaiting the broker");
    }

    @Test
    void stopsRetryingRegistrationWhenApplicationShutdownStarts() throws Exception {
        Thread thread = startTimer(false);

        domibusShutdownService.beginShutdown();
        thread.join(3000);

        assertFalse(thread.isAlive(), "The next retry must observe shutdown and cancel its timer");
        assertTrue(thread.isDaemon(), "A blocked metrics initialization must not keep the JVM alive");
    }

    private Thread startTimer(boolean brokerReady) throws Exception {
        when(jmsQueuesCountSet.isNodeReady()).thenAnswer(invocation -> {
            timerThread.set(Thread.currentThread());
            timerStarted.countDown();
            return brokerReady;
        });
        jmsQueueCountSetScheduler.initialize();
        boolean started = timerStarted.await(3, TimeUnit.SECONDS);
        assertTrue(started, "The real timer must attempt queue registration");
        return timerThread.get();
    }
}
