package eu.domibus.core.shutdown;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.core.scheduler.DomibusQuartzThreadExecutor;
import org.junit.jupiter.api.Test;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.listeners.SchedulerListenerSupport;
import org.quartz.simpl.RAMJobStore;
import org.quartz.spi.JobFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;

import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME;
import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_MSH_TASK_EXECUTOR_BEAN_NAME;
import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_TASK_EXECUTOR_BEAN_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

/**
 * Uses isolated Spring and Quartz resources because these regressions deliberately stop executors and
 * replace SpringContextProvider. Closing the shared AbstractTomcatTestIT resources would affect other tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownCoordinatorQuartzTest {

    @Test
    void zeroGraceKeepsJobExecutorOpenUntilTheRealQuartzHandoffFinishes() throws Exception {
        CountDownLatch jobFactoryEntered = new CountDownLatch(1);
        CountDownLatch releaseJobFactory = new CountDownLatch(1);
        CountDownLatch jobExecuted = new CountDownLatch(1);
        CountDownLatch schedulerShutdownCompleted = new CountDownLatch(1);
        try (ShutdownResources resources = new ShutdownResources()) {
            Job job = jobExecutionContext -> jobExecuted.countDown();
            Scheduler scheduler = resources.createScheduler((bundle, quartzScheduler) -> {
                // Quartz has fired the trigger and passed its last halt check before calling the factory.
                jobFactoryEntered.countDown();
                awaitRelease(releaseJobFactory);
                return job;
            });
            scheduler.getListenerManager().addSchedulerListener(new SchedulerListenerSupport() {
                @Override
                public void schedulerShutdown() {
                    schedulerShutdownCompleted.countDown();
                }
            });
            JobDetail jobDetail = JobBuilder.newJob(TestJob.class).withIdentity("handoff-job").build();
            Trigger trigger = TriggerBuilder.newTrigger().withIdentity("handoff-trigger").startNow().build();
            scheduler.scheduleJob(jobDetail, trigger);
            scheduler.start();
            try {
                boolean jobCreationStarted = jobFactoryEntered.await(5, TimeUnit.SECONDS);
                assertTrue(jobCreationStarted, "The real Quartz scheduling loop must reach job creation");

                Future<Boolean> preparation = resources.beginShutdown();
                boolean schedulerShutdownReturned = schedulerShutdownCompleted.await(5, TimeUnit.SECONDS);
                assertTrue(schedulerShutdownReturned, "Quartz shutdown must return while its actual loop is still handing off the job");
                assertThrows(TimeoutException.class, () -> preparation.get(150, TimeUnit.MILLISECONDS),
                        "Scheduler shutdown alone must not finish preparation while its real loop is handing off a job");
                assertFalse(resources.getTaskExecutor().getThreadPoolExecutor().isShutdown(),
                        "An in-progress Quartz handoff must still be able to submit its job after scheduler.shutdown(true)");
                assertFalse(preparation.isDone(), "The native scheduler loop is still inside the job factory");
                assertEquals(0, resources.getLongRunningShutdownCount(),
                        "Waiting for Quartz infrastructure must leave the shared long-running pool open");

                releaseJobFactory.countDown();
                boolean jobCompleted = jobExecuted.await(5, TimeUnit.SECONDS);
                assertTrue(jobCompleted, "The acquired job must be accepted by the still-open ordinary executor");
                boolean shutdownPrepared = preparation.get(5, TimeUnit.SECONDS);
                assertTrue(shutdownPrepared);
                assertEquals(0, resources.getRejectedJobCount(), "Shutdown must not reject the acquired Quartz job");
                assertTrue(resources.getTaskExecutor().getThreadPoolExecutor().isTerminated());
                assertEquals(1, resources.getLongRunningShutdownCount());
            } finally {
                releaseJobFactory.countDown();
            }
        }
    }

    @Test
    void keepsLongRunningPoolOpenForMshFollowUpAndClosesItOnceAfterward() throws Exception {
        CountDownLatch mshTaskEntered = new CountDownLatch(1);
        CountDownLatch releaseMshTask = new CountDownLatch(1);
        CountDownLatch lateTaskEntered = new CountDownLatch(1);
        CountDownLatch releaseLateTask = new CountDownLatch(1);
        AtomicReference<Future<?>> lateTask = new AtomicReference<>();
        try (ShutdownResources resources = new ShutdownResources()) {
            Future<?> mshTask = resources.getMshTaskExecutor().submit(() -> {
                mshTaskEntered.countDown();
                awaitRelease(releaseMshTask);
                Future<?> submittedTask = resources.getLongRunningTaskExecutor().submit(() -> {
                    lateTaskEntered.countDown();
                    awaitRelease(releaseLateTask);
                });
                lateTask.set(submittedTask);
            });
            try {
                boolean mshTaskStarted = mshTaskEntered.await(5, TimeUnit.SECONDS);
                assertTrue(mshTaskStarted);
                Future<Boolean> preparation = resources.beginShutdown();
                boolean mshShutdownStarted = resources.getMshShutdownEntered().await(5, TimeUnit.SECONDS);
                assertTrue(mshShutdownStarted, "Ordinary executor cleanup must finish before the late MSH handoff");
                assertEquals(0, resources.getLongRunningShutdownCount(),
                        "The long-running pool must remain open while MSH processing can submit follow-up work");

                releaseMshTask.countDown();
                mshTask.get(5, TimeUnit.SECONDS);
                boolean lateTaskStarted = lateTaskEntered.await(5, TimeUnit.SECONDS);
                assertTrue(lateTaskStarted);
                assertThrows(TimeoutException.class, () -> preparation.get(150, TimeUnit.MILLISECONDS),
                        "Late long-running work must finish before preparation authorizes dependency teardown");

                releaseLateTask.countDown();
                lateTask.get().get(5, TimeUnit.SECONDS);
                boolean shutdownPrepared = preparation.get(5, TimeUnit.SECONDS);
                assertTrue(shutdownPrepared);
                assertTrue(resources.getTaskExecutor().getThreadPoolExecutor().isTerminated());
                assertEquals(1, resources.getLongRunningShutdownCount(),
                        "Close the long-running pool once, after its producers have finished");
            } finally {
                releaseMshTask.countDown();
                releaseLateTask.countDown();
            }
        }
    }

    /** Keeps the handoff blocked when shutdown wakes the actual Quartz infrastructure worker. */
    private static void awaitRelease(CountDownLatch release) {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean interrupted = false;
        try {
            while (release.getCount() != 0) {
                long remainingNanos = deadlineNanos - System.nanoTime();
                assertTrue(remainingNanos > 0, "The test must release its blocked task within ten seconds");
                try {
                    boolean released = release.await(remainingNanos, TimeUnit.NANOSECONDS);
                    assertTrue(released, "The test must release its blocked task within ten seconds");
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void startDaemonThread(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    /** Quartz requires a job class in its metadata; the test's JobFactory supplies the executable job. */
    public static class TestJob implements Job {

        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    private static class ShutdownResources implements AutoCloseable {

        private final ApplicationContext previousContext = SpringContextProvider.getApplicationContext();

        private final GenericApplicationContext applicationContext = new GenericApplicationContext();

        private final ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();

        private final SimpleThreadPoolTaskExecutor longRunningTaskExecutor;

        private final SimpleThreadPoolTaskExecutor mshTaskExecutor;

        private final CountDownLatch mshShutdownEntered = new CountDownLatch(1);

        private final AtomicInteger longRunningShutdownCount = new AtomicInteger();

        private final AtomicInteger rejectedJobs = new AtomicInteger();

        private Scheduler scheduler;

        private ShutdownResources() {
            SimpleThreadPoolTaskExecutor longRunningPool = new SimpleThreadPoolTaskExecutor();
            longRunningTaskExecutor = spy(longRunningPool);
            doAnswer(invocation -> {
                longRunningShutdownCount.incrementAndGet();
                return invocation.callRealMethod();
            }).when(longRunningTaskExecutor).shutdown(true);
            SimpleThreadPoolTaskExecutor mshPool = new SimpleThreadPoolTaskExecutor();
            mshTaskExecutor = spy(mshPool);
            doAnswer(invocation -> {
                mshShutdownEntered.countDown();
                return invocation.callRealMethod();
            }).when(mshTaskExecutor).shutdown(true);
            taskExecutor.setCorePoolSize(1);
            taskExecutor.setMaxPoolSize(1);
            taskExecutor.setDaemon(true);
            taskExecutor.setThreadNamePrefix("shutdown-regression-job-");
            taskExecutor.setRejectedExecutionHandler((task, executor) -> {
                rejectedJobs.incrementAndGet();
                throw new RejectedExecutionException("Quartz job rejected during shutdown regression");
            });
            longRunningTaskExecutor.setThreadCount(1);
            longRunningTaskExecutor.setMakeThreadsDaemons(true);
            mshTaskExecutor.setThreadCount(1);
            mshTaskExecutor.setMakeThreadsDaemons(true);
            applicationContext.registerBean(DOMIBUS_TASK_EXECUTOR_BEAN_NAME, ThreadPoolTaskExecutor.class, () -> taskExecutor);
            applicationContext.registerBean(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME,
                    SimpleThreadPoolTaskExecutor.class, () -> longRunningTaskExecutor);
            applicationContext.registerBean(DOMIBUS_MSH_TASK_EXECUTOR_BEAN_NAME,
                    SimpleThreadPoolTaskExecutor.class, () -> mshTaskExecutor);
            applicationContext.refresh();
            SpringContextProvider springContextProvider = new SpringContextProvider();
            springContextProvider.setApplicationContext(applicationContext);
        }

        private ThreadPoolTaskExecutor getTaskExecutor() {
            return taskExecutor;
        }

        private SimpleThreadPoolTaskExecutor getLongRunningTaskExecutor() {
            return longRunningTaskExecutor;
        }

        private SimpleThreadPoolTaskExecutor getMshTaskExecutor() {
            return mshTaskExecutor;
        }

        private CountDownLatch getMshShutdownEntered() {
            return mshShutdownEntered;
        }

        private int getLongRunningShutdownCount() {
            return longRunningShutdownCount.get();
        }

        private int getRejectedJobCount() {
            return rejectedJobs.get();
        }

        private Scheduler createScheduler(JobFactory jobFactory) throws Exception {
            Properties properties = new Properties();
            properties.setProperty("org.quartz.jobStore.class", RAMJobStore.class.getName());
            properties.setProperty("org.quartz.threadExecutor.class", DomibusQuartzThreadExecutor.class.getName());
            properties.setProperty("org.quartz.scheduler.skipUpdateCheck", "true");
            String schedulerName = "shutdown-handoff-" + UUID.randomUUID();
            SchedulerFactoryBean schedulerFactoryBean = new SchedulerFactoryBean();
            schedulerFactoryBean.setSchedulerName(schedulerName);
            schedulerFactoryBean.setTaskExecutor(taskExecutor);
            schedulerFactoryBean.setQuartzProperties(properties);
            schedulerFactoryBean.setJobFactory(jobFactory);
            schedulerFactoryBean.setAutoStartup(false);
            schedulerFactoryBean.afterPropertiesSet();
            scheduler = schedulerFactoryBean.getScheduler();
            applicationContext.getBeanFactory().registerSingleton("scheduler", scheduler);
            return scheduler;
        }

        private Future<Boolean> beginShutdown() {
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("domibus.environment.server.name", "tomcat")
                    .withProperty("domibus.shutdown.timeout", "10")
                    .withProperty("domibus.shutdown.grace.period", "0");
            DomibusShutdownService domibusShutdownService = new DomibusShutdownService(environment);
            DomibusShutdownCoordinator domibusShutdownCoordinator =
                    new DomibusShutdownCoordinator(applicationContext, domibusShutdownService);
            FutureTask<Boolean> preparation = new FutureTask<>(domibusShutdownCoordinator::prepareShutdownWithinDeadline);
            startDaemonThread("shutdown-regression-prepare", preparation);
            return preparation;
        }

        @Override
        public void close() throws Exception {
            // Bound provider cleanup too; a regression must not leave the test runner waiting indefinitely.
            FutureTask<Void> cleanup = new FutureTask<>(() -> {
                if (scheduler != null) {
                    scheduler.shutdown(false);
                }
                DomibusQuartzThreadExecutor.interruptQuartzInfrastructureThreads();
                taskExecutor.getThreadPoolExecutor().shutdownNow();
                mshTaskExecutor.shutdown(true);
                longRunningTaskExecutor.shutdown(true);
                applicationContext.close();
                return null;
            });
            try {
                startDaemonThread("shutdown-regression-cleanup", cleanup);
                cleanup.get(5, TimeUnit.SECONDS);
            } finally {
                SpringContextProvider springContextProvider = new SpringContextProvider();
                springContextProvider.setApplicationContext(previousContext);
            }
        }
    }
}
