package eu.domibus.core.scheduler;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.core.shutdown.DomibusShutdownService;
import jakarta.jms.ConnectionFactory;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.impl.StdSchedulerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs a real Quartz job against the shared status service and broker to verify that shutdown stops later batches.
 * The scheduler and shutdown signal are isolated so the shared application remains available to subsequent tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusQuartzShutdownIT extends AbstractTomcatTestIT {

    @Autowired
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Autowired
    private Environment environment;

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Autowired
    private BrokerService brokerService;

    private final CountDownLatch firstBatchDispatched = new CountDownLatch(1);

    private final CountDownLatch releaseNextBatch = new CountDownLatch(1);

    private final CountDownLatch jobFinished = new CountDownLatch(1);

    private final AtomicReference<Throwable> jobFailure = new AtomicReference<>();

    private Object quartzStatusServiceTarget;

    private DomibusShutdownService originalDomibusShutdownService;

    private DomibusShutdownService domibusShutdownService;

    private Scheduler scheduler;

    private ActiveMQQueue activeMQQueue;

    private JmsTemplate jmsTemplate;

    @BeforeEach
    void prepareScheduledDispatch() throws Exception {
        quartzStatusServiceTarget = AopTestUtils.getUltimateTargetObject(domibusQuartzStatusService);
        originalDomibusShutdownService = (DomibusShutdownService) ReflectionTestUtils.getField(
                quartzStatusServiceTarget, "domibusShutdownService");
        domibusShutdownService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(quartzStatusServiceTarget, "domibusShutdownService", domibusShutdownService);

        String queueName = "domibus.jms.shutdown.it." + UUID.randomUUID();
        activeMQQueue = new ActiveMQQueue(queueName);
        // The application user can consume predeclared queues, but cannot create them.
        brokerService.getDestination(activeMQQueue);
        jmsTemplate = new JmsTemplate(connectionFactory);
        jmsTemplate.setReceiveTimeout(200);

        Properties properties = new Properties();
        properties.setProperty("org.quartz.scheduler.instanceName", "shutdown-dispatch-" + UUID.randomUUID());
        properties.setProperty("org.quartz.scheduler.skipUpdateCheck", "true");
        properties.setProperty("org.quartz.scheduler.makeSchedulerThreadDaemon", "true");
        properties.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        properties.setProperty("org.quartz.threadPool.class", "org.quartz.simpl.SimpleThreadPool");
        properties.setProperty("org.quartz.threadPool.threadCount", "1");
        properties.setProperty("org.quartz.threadPool.makeThreadsDaemons", "true");
        StdSchedulerFactory stdSchedulerFactory = new StdSchedulerFactory(properties);
        scheduler = stdSchedulerFactory.getScheduler();
        scheduler.setJobFactory((bundle, executingScheduler) -> this::dispatchBatches);
    }

    @AfterEach
    void releaseOwnedResources() throws Exception {
        releaseNextBatch.countDown();
        try {
            if (scheduler != null) {
                FutureTask<Void> schedulerShutdown = new FutureTask<>(() -> {
                    scheduler.shutdown(true);
                    return null;
                });
                Thread cleanupThread = new Thread(schedulerShutdown, "quartz-shutdown-it-cleanup");
                cleanupThread.setDaemon(true);
                cleanupThread.start();
                schedulerShutdown.get(5, TimeUnit.SECONDS);
            }
        } finally {
            if (originalDomibusShutdownService != null) {
                ReflectionTestUtils.setField(quartzStatusServiceTarget, "domibusShutdownService", originalDomibusShutdownService);
            }
            if (activeMQQueue != null) {
                brokerService.removeDestination(activeMQQueue);
            }
        }
    }

    @Test
    void applicationShutdownStopsTheNextBatchBeforeQuartzStandby() throws Exception {
        dispatchFirstBatch();

        domibusShutdownService.beginShutdown();

        assertTrue(scheduler.isStarted());
        assertFalse(scheduler.isInStandbyMode(), "Application shutdown must be visible before the standby request completes");
        finishJobAndAssertNoLaterDispatch();
    }

    @Test
    void schedulerStandbyStopsTheNextBatchWithoutApplicationShutdown() throws Exception {
        dispatchFirstBatch();

        scheduler.standby();

        assertFalse(domibusShutdownService.isStopping());
        finishJobAndAssertNoLaterDispatch();
    }

    private void dispatchFirstBatch() throws Exception {
        JobDetail jobDetail = JobBuilder.newJob(DispatchJob.class).withIdentity("shutdown-dispatch").build();
        Trigger trigger = TriggerBuilder.newTrigger().withIdentity("shutdown-dispatch-trigger").startNow().build();
        scheduler.scheduleJob(jobDetail, trigger);
        scheduler.start();

        boolean dispatched = firstBatchDispatched.await(5, TimeUnit.SECONDS);
        assertNull(jobFailure.get(), "The scheduler must execute its first batch successfully");
        assertTrue(dispatched, "A running scheduler must dispatch its first batch");
        Object acceptedMessage = jmsTemplate.receiveAndConvert(activeMQQueue);
        assertEquals("accepted batch", acceptedMessage);
    }

    private void finishJobAndAssertNoLaterDispatch() throws Exception {
        releaseNextBatch.countDown();
        boolean finished = jobFinished.await(5, TimeUnit.SECONDS);
        assertTrue(finished, "The current job must return after observing the stop signal");
        assertNull(jobFailure.get(), "Stopping between batches must not fail the current job");
        Object laterMessage = jmsTemplate.receiveAndConvert(activeMQQueue);
        assertNull(laterMessage, "The next batch must remain pending after the stop signal");
    }

    private void dispatchBatches(JobExecutionContext context) throws JobExecutionException {
        try {
            if (domibusQuartzStatusService.isSchedulerRunning(context)) {
                jmsTemplate.convertAndSend(activeMQQueue, "accepted batch");
            }
            firstBatchDispatched.countDown();
            boolean released = releaseNextBatch.await(10, TimeUnit.SECONDS);
            if (!released) {
                throw new JobExecutionException("Timed out waiting to release the next dispatch batch");
            }
            if (domibusQuartzStatusService.isSchedulerRunning(context)) {
                jmsTemplate.convertAndSend(activeMQQueue, "later batch");
            }
        } catch (Exception exception) {
            jobFailure.set(exception);
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new JobExecutionException(exception);
        } finally {
            jobFinished.countDown();
        }
    }

    /** Quartz stores the job type; the JobFactory supplies the executable test job. */
    public static class DispatchJob implements Job {

        @Override
        public void execute(JobExecutionContext context) {
        }
    }
}
