package eu.domibus.core.shutdown;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import eu.domibus.core.scheduler.DomibusQuartzThreadExecutor;
import eu.domibus.messaging.DomibusStoppingException;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.listener.MessageListenerContainer;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownCoordinatorTest {

    private DomibusShutdownService service(long seconds) {
        return service(seconds, 0);
    }

    private DomibusShutdownService service(long seconds, long gracePeriodSeconds) {
        String timeoutSeconds = Long.toString(seconds);
        String graceSeconds = Long.toString(gracePeriodSeconds);
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", timeoutSeconds)
                .withProperty("domibus.shutdown.grace.period", graceSeconds);
        return new DomibusShutdownService(mockEnvironment);
    }

    @Test
    void requestsEveryListenerShutdownEvenWhenOneProviderCallBlocks() throws Exception {
        DomibusShutdownService service = service(10);
        DefaultMessageListenerContainer first = mock(DefaultMessageListenerContainer.class);
        DefaultMessageListenerContainer second = mock(DefaultMessageListenerContainer.class);
        CountDownLatch requested = new CountDownLatch(2);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        doAnswer(invocation -> {
            requested.countDown();
            boolean providerReleased = releaseProvider.await(2, TimeUnit.SECONDS);
            assertTrue(providerReleased);
            return null;
        }).when(first).shutdown();
        doAnswer(invocation -> {
            requested.countDown();
            return null;
        }).when(second).shutdown();
        try (GenericApplicationContext context = new GenericApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            context.getBeanFactory().registerSingleton("first", first);
            context.getBeanFactory().registerSingleton("second", second);
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            Future<Boolean> prepared = executor.submit(coordinator::prepareShutdownWithinDeadline);
            try {
                boolean shutdownRequested = requested.await(2, TimeUnit.SECONDS);
                assertTrue(shutdownRequested);
                assertFalse(prepared.isDone());
            } finally {
                releaseProvider.countDown();
            }
            boolean shutdownPrepared = prepared.get(2, TimeUnit.SECONDS);
            assertTrue(shutdownPrepared);
            verify(first).shutdown();
            verify(second).shutdown();
            assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, coordinator.getOutcome());
        }
    }

    @Test
    void snapshotsExistingDomainPluginAndAnnotationResourcesWithoutStoppingDuplicatesTwice() throws Exception {
        DefaultMessageListenerContainer domain = mock(DefaultMessageListenerContainer.class);
        DefaultMessageListenerContainer plugin = mock(DefaultMessageListenerContainer.class);
        DefaultMessageListenerContainer annotated = mock(DefaultMessageListenerContainer.class);
        MessageListenerContainerInitializer initializer = mock(MessageListenerContainerInitializer.class);
        List<MessageListenerContainer> dynamicListeners = List.of(domain, plugin);
        when(initializer.getListenerContainersForShutdown()).thenReturn(dynamicListeners);
        JmsListenerEndpointRegistry jmsListenerEndpointRegistry = mock(JmsListenerEndpointRegistry.class);
        when(jmsListenerEndpointRegistry.getListenerContainers()).thenReturn(List.of(plugin, annotated));
        Scheduler scheduler = mock(Scheduler.class);
        Scheduler dynamicScheduler = mock(Scheduler.class);
        DomibusQuartzStarter starter = mock(DomibusQuartzStarter.class);
        List<Scheduler> schedulers = List.of(scheduler, dynamicScheduler);
        when(starter.getSchedulersForShutdown()).thenReturn(schedulers);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("domain", domain);
            context.getBeanFactory().registerSingleton("initializer", initializer);
            context.getBeanFactory().registerSingleton("jmsListenerEndpointRegistry", jmsListenerEndpointRegistry);
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.getBeanFactory().registerSingleton("starter", starter);
            context.refresh();

            DomibusShutdownService service = service(10);
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
            assertTrue(shutdownPrepared);
            assertTrue(context.isActive());
            assertTrue(service.isStopping());
            assertThrows(DomibusStoppingException.class, service::checkSubmissionAllowed);
            for (DefaultMessageListenerContainer listener : List.of(domain, plugin, annotated)) {
                verify(listener).shutdown();
            }
            verify(scheduler).standby();
            verify(scheduler).shutdown(true);
            verify(dynamicScheduler).standby();
            verify(dynamicScheduler).shutdown(true);
            verify(initializer).getListenerContainersForShutdown();
            verify(starter).getSchedulersForShutdown();
            verify(jmsListenerEndpointRegistry).getListenerContainers();
            assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, coordinator.getOutcome());
        }
    }

    @Test
    void waitsTheConfiguredGracePeriodEvenWhenThereIsNoObservedActivity() {
        DomibusShutdownService service = service(5, 1);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            long started = System.nanoTime();

            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();

            long elapsedNanos = System.nanoTime() - started;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            assertTrue(shutdownPrepared);
            assertTrue(elapsedMillis >= 900, "An idle application must still receive the configured grace period");
            assertTrue(elapsedMillis < 4000, "The grace period must not consume the entire shutdown budget");
            assertTrue(context.isActive());
        }
    }

    @Test
    void firstSignalStopsIntakeButKeepsExecutorsAvailableForFollowUpDuringGrace() throws Exception {
        DomibusShutdownService service = service(5, 1);
        ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
        threadPoolTaskExecutor.setCorePoolSize(1);
        Scheduler scheduler = mock(Scheduler.class);
        DefaultMessageListenerContainer listener = mock(DefaultMessageListenerContainer.class);
        CountDownLatch intakeStopsRequested = new CountDownLatch(2);
        doAnswer(invocation -> {
            intakeStopsRequested.countDown();
            return null;
        }).when(scheduler).standby();
        doAnswer(invocation -> {
            intakeStopsRequested.countDown();
            return null;
        }).when(listener).stop();
        try (GenericApplicationContext context = new GenericApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            context.registerBean("taskExecutor", ThreadPoolTaskExecutor.class, () -> threadPoolTaskExecutor);
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.getBeanFactory().registerSingleton("listener", listener);
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);

            coordinator.beginShutdown();
            boolean intakeStopped = intakeStopsRequested.await(2, TimeUnit.SECONDS);
            assertTrue(intakeStopped);
            assertFalse(threadPoolTaskExecutor.getThreadPoolExecutor().isShutdown());
            verify(listener, never()).shutdown();
            verify(scheduler, never()).shutdown(true);
            Future<String> followUp = threadPoolTaskExecutor.submit(() -> "completed");
            String followUpResult = followUp.get(2, TimeUnit.SECONDS);
            assertEquals("completed", followUpResult);

            Future<Boolean> prepared = executor.submit(coordinator::prepareShutdownWithinDeadline);
            boolean shutdownPrepared = prepared.get(3, TimeUnit.SECONDS);
            assertTrue(shutdownPrepared);
            assertTrue(threadPoolTaskExecutor.getThreadPoolExecutor().isTerminated());
            verify(listener).shutdown();
            verify(listener).stop();
            verify(scheduler).standby();
            verify(scheduler).shutdown(true);
        }
    }

    @Test
    void preparationDoesNotRestartGraceAfterTheFirstShutdownSignal() throws Exception {
        DomibusShutdownService service = service(5, 1);
        service.beginShutdown();
        long gracePeriodRemainingMillis = service.gracePeriodRemainingMillis();
        Thread.sleep(gracePeriodRemainingMillis + 25);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            long started = System.nanoTime();

            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();

            long elapsedNanos = System.nanoTime() - started;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            assertTrue(shutdownPrepared);
            assertTrue(elapsedMillis < 750, "Preparation must use the grace period started by the first signal");
        }
    }

    @Test
    void timeSpentWritingTheDrainingLogCountsTowardTheGracePeriod() throws Exception {
        DomibusShutdownService shutdownService = service(30, 10);
        DomibusShutdownService service = spy(shutdownService);
        AtomicBoolean drainingLogFinished = new AtomicBoolean();
        doAnswer(invocation -> drainingLogFinished.get() ? 0L : 10_000L)
                .when(service).gracePeriodRemainingMillis();
        CountDownLatch loggingEntered = new CountDownLatch(1);
        CountDownLatch releaseLogging = new CountDownLatch(1);
        AtomicReference<Thread> preparationWorker = new AtomicReference<>();
        Logger logger = (Logger) LoggerFactory.getLogger(DomibusShutdownCoordinator.class);
        AppenderBase<ILoggingEvent> blocked = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                if (!event.getFormattedMessage().contains("phase [DRAINING]")) return;
                preparationWorker.set(Thread.currentThread());
                loggingEntered.countDown();
                awaitInfrastructureRelease(releaseLogging);
                // Advance the simulated grace deadline while the logging sink holds the worker.
                drainingLogFinished.set(true);
            }
        };
        blocked.start();
        logger.addAppender(blocked);
        try (GenericApplicationContext context = new GenericApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            Future<Boolean> prepared = executor.submit(coordinator::prepareShutdownWithinDeadline);
            try {
                boolean loggingStarted = loggingEntered.await(2, TimeUnit.SECONDS);
                assertTrue(loggingStarted);
                assertFalse(prepared.isDone());
                releaseLogging.countDown();

                boolean shutdownPrepared = prepared.get(2, TimeUnit.SECONDS);

                assertTrue(shutdownPrepared, "The expired grace period must not be slept again after logging returns");
            } finally {
                releaseLogging.countDown();
                Thread worker = preparationWorker.get();
                if (worker != null) {
                    worker.interrupt();
                    worker.join(2000);
                    assertFalse(worker.isAlive());
                }
            }
        } finally {
            releaseLogging.countDown();
            logger.detachAppender(blocked);
            blocked.stop();
        }
    }

    @Test
    void providerFailureDoesNotPermitDependencyTeardown() throws Exception {
        Scheduler scheduler = mock(Scheduler.class);
        SchedulerException shutdownFailure = new SchedulerException("Cannot stop scheduler");
        doThrow(shutdownFailure).when(scheduler).shutdown(true);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.refresh();
            DomibusShutdownService service = service(10);
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);

            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
            assertFalse(shutdownPrepared);

            assertTrue(context.isActive());
            assertEquals(DomibusShutdownCoordinator.Outcome.FAILED, coordinator.getOutcome());
        }
    }

    @Test
    void providerLinkageFailureCannotBeMistakenForSuccessfulShutdown() throws Exception {
        Scheduler scheduler = mock(Scheduler.class);
        LinkageError shutdownFailure = new LinkageError("Provider cannot load its cleanup dependency");
        doThrow(shutdownFailure).when(scheduler).shutdown(true);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.refresh();

            DomibusShutdownService service = service(10);
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
            assertFalse(shutdownPrepared);
        }
    }

    @Test
    void blockedSchedulerStandbyCannotExtendTheShutdownDeadline() throws Exception {
        Scheduler scheduler = mock(Scheduler.class);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            awaitInfrastructureRelease(release);
            return null;
        }).when(scheduler).standby();
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.refresh();
            try {
                long started = System.nanoTime();
                DomibusShutdownService service = service(1);
                DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);

                boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
                assertFalse(shutdownPrepared);

                long elapsedNanos = System.nanoTime() - started;
                long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
                assertTrue(elapsedMillis < 5000, "A blocked provider call must not extend the deadline");
                verify(scheduler, timeout(2000)).shutdown(true);
                assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void preparationThatFinishesAfterTheDeadlineCannotAuthorizeLaterTeardown() throws Exception {
        DomibusShutdownService service = service(1);
        CountDownLatch loggingEntered = new CountDownLatch(1);
        CountDownLatch releaseLogging = new CountDownLatch(1);
        AtomicReference<Thread> preparationWorker = new AtomicReference<>();
        Logger logger = (Logger) LoggerFactory.getLogger(DomibusShutdownCoordinator.class);
        AppenderBase<ILoggingEvent> blocked = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                if (!event.getFormattedMessage().contains("phase [STOPPING_INTAKE]")) return;
                preparationWorker.set(Thread.currentThread());
                loggingEntered.countDown();
                try {
                    releaseLogging.await();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        blocked.start();
        logger.addAppender(blocked);
        try (GenericApplicationContext context = new GenericApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            Future<Boolean> firstAttempt = executor.submit(coordinator::prepareShutdownWithinDeadline);
            try {
                boolean loggingStarted = loggingEntered.await(2, TimeUnit.SECONDS);
                assertTrue(loggingStarted);
                boolean firstPreparationCompleted = firstAttempt.get(5, TimeUnit.SECONDS);
                assertFalse(firstPreparationCompleted);
                assertEquals(0, service.remainingMillis());
            } finally {
                releaseLogging.countDown();
                Thread worker = preparationWorker.get();
                if (worker != null) {
                    worker.join(2000);
                    assertFalse(worker.isAlive());
                }
            }

            boolean laterPreparationCompleted = coordinator.prepareShutdownWithinDeadline();
            assertFalse(laterPreparationCompleted,
                    "A late preparation result must not reverse an expired shutdown decision");
            assertTrue(context.isActive());
            assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
        } finally {
            releaseLogging.countDown();
            logger.detachAppender(blocked);
            blocked.stop();
        }
    }

    @Test
    void cachedSuccessfulPreparationCannotStartTeardownAfterItsDeadline() throws Exception {
        DomibusShutdownService service = service(1);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            boolean initialPreparationCompleted = coordinator.prepareShutdownWithinDeadline();
            assertTrue(initialPreparationCompleted);
            long remainingMillis = service.remainingMillis();
            TimeUnit.MILLISECONDS.sleep(remainingMillis + 20);

            boolean laterPreparationCompleted = coordinator.prepareShutdownWithinDeadline();
            assertFalse(laterPreparationCompleted);

            assertEquals(0, service.remainingMillis());
            assertTrue(context.isActive());
            assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
        }
    }

    @Test
    void printingOutcomeDoesNotChangeAnAlreadyCompletedResult() {
        DomibusShutdownService shutdownService = service(10);
        DomibusShutdownService service = spy(shutdownService);
        AtomicLong remainingMillis = new AtomicLong(10_000);
        doAnswer(invocation -> remainingMillis.get()).when(service).remainingMillis();
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            coordinator.runTeardownAndAwaitWithinDeadline(() -> { });
            remainingMillis.set(0);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            PrintStream previousErrorStream = System.err;
            try (PrintStream errorStream = new PrintStream(output)) {
                System.setErr(errorStream);
                coordinator.printOutcome();
            } finally {
                System.setErr(previousErrorStream);
            }

            assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, coordinator.getOutcome());
            assertTrue(output.toString().contains("Domibus shutdown result: outcome [COMPLETED]"));
            assertFalse(output.toString().contains("shutdown complete"));
        }
    }

    @Test
    void teardownCompletionRecordsAnExpiredDeadlineBeforePrinting() {
        DomibusShutdownService shutdownService = service(10);
        DomibusShutdownService service = spy(shutdownService);
        AtomicLong remainingMillis = new AtomicLong(10_000);
        doAnswer(invocation -> remainingMillis.get()).when(service).remainingMillis();
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.refresh();
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);

            coordinator.runTeardownAndAwaitWithinDeadline(() -> remainingMillis.set(0));

            assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
            coordinator.teardownFailed(new IllegalStateException("A provider failed after the deadline"));
            assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome(),
                    "A later provider failure must not replace the timeout diagnosis");
        }
    }

    @Test
    void waitsForActualQuartzPoolWorkersBeforeAllowingDependencyTeardown() throws Exception {
        CountDownLatch infrastructureEntered = new CountDownLatch(1);
        CountDownLatch releaseInfrastructure = new CountDownLatch(1);
        CountDownLatch schedulerStopped = new CountDownLatch(1);
        AtomicReference<Thread> actualWorker = new AtomicReference<>();
        AtomicReference<Thread> mshWorker = new AtomicReference<>();
        AtomicBoolean dependenciesDestroyed = new AtomicBoolean();
        SimpleThreadPoolTaskExecutor quartzPool = new SimpleThreadPoolTaskExecutor();
        quartzPool.setThreadCount(1);
        SimpleThreadPoolTaskExecutor mshPool = new SimpleThreadPoolTaskExecutor();
        mshPool.setThreadCount(1);
        // Quartz interrupts and joins this Thread, but Domibus executes its run method on a pool worker.
        Thread quartzInfrastructure = new Thread(() -> {
            actualWorker.set(Thread.currentThread());
            infrastructureEntered.countDown();
            awaitInfrastructureRelease(releaseInfrastructure);
        }, "synthetic-quartz-infrastructure");
        Scheduler scheduler = mock(Scheduler.class);
        doAnswer(invocation -> {
            quartzInfrastructure.interrupt();
            quartzInfrastructure.join(1000);
            schedulerStopped.countDown();
            return null;
        }).when(scheduler).shutdown(true);
        try (GenericApplicationContext context = new GenericApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            context.registerBean("quartzPool", SimpleThreadPoolTaskExecutor.class, () -> quartzPool);
            context.registerBean("mshPool", SimpleThreadPoolTaskExecutor.class, () -> mshPool);
            context.registerBean("database", DisposableBean.class, () -> () -> dependenciesDestroyed.set(true));
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.refresh();
            Future<?> mshTask = mshPool.submit(() -> mshWorker.set(Thread.currentThread()));
            mshTask.get(2, TimeUnit.SECONDS);
            quartzPool.execute(quartzInfrastructure);
            try {
                boolean infrastructureStarted = infrastructureEntered.await(2, TimeUnit.SECONDS);
                assertTrue(infrastructureStarted);
                assertNotSame(quartzInfrastructure, actualWorker.get());
                assertEquals(Thread.State.NEW, quartzInfrastructure.getState());
                DomibusShutdownService service = service(10);
                DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
                Future<Boolean> prepared = executor.submit(coordinator::prepareShutdownWithinDeadline);
                boolean schedulerStoppedInTime = schedulerStopped.await(2, TimeUnit.SECONDS);
                assertTrue(schedulerStoppedInTime);

                assertThrows(TimeoutException.class, () -> prepared.get(100, TimeUnit.MILLISECONDS),
                        "Scheduler shutdown alone does not join the actual infrastructure pool worker");
                assertTrue(context.isActive());
                assertFalse(dependenciesDestroyed.get());
                releaseInfrastructure.countDown();

                boolean shutdownPrepared = prepared.get(2, TimeUnit.SECONDS);
                assertTrue(shutdownPrepared);
                assertFalse(actualWorker.get().isAlive(), "The actual infrastructure worker must have terminated");
                assertFalse(mshWorker.get().isAlive(), "All owned Quartz-backed pools must stop before teardown");
            } finally {
                releaseInfrastructure.countDown();
                quartzPool.shutdown(true);
                mshPool.shutdown(true);
            }
        }
    }

    @Test
    void wakesQuartzInfrastructureWorkersSleepingOutTheirInterval() throws Exception {
        SimpleThreadPoolTaskExecutor quartzPool = new SimpleThreadPoolTaskExecutor();
        quartzPool.setThreadCount(1);
        AtomicBoolean schedulerShutDown = new AtomicBoolean();
        CountDownLatch sleeping = new CountDownLatch(1);
        // Models Quartz's misfire handler: a Thread object whose run method sleeps out its interval on a pool worker.
        Thread misfireHandler = new Thread(() -> {
            while (!schedulerShutDown.get()) {
                try {
                    sleeping.countDown();
                    Thread.sleep(60_000);
                } catch (InterruptedException ignored) {
                    // The loop re-checks its shutdown flag, as Quartz does.
                }
            }
        }, "synthetic-misfire-handler");
        Scheduler scheduler = mock(Scheduler.class);
        doAnswer(invocation -> {
            schedulerShutDown.set(true);
            misfireHandler.interrupt();
            return null;
        }).when(scheduler).shutdown(true);
        ApplicationContext previousContext = SpringContextProvider.getApplicationContext();
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.registerBean(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME, SimpleThreadPoolTaskExecutor.class, () -> quartzPool);
            context.getBeanFactory().registerSingleton("scheduler", scheduler);
            context.refresh();
            SpringContextProvider springContextProvider = new SpringContextProvider();
            springContextProvider.setApplicationContext(context);
            DomibusQuartzThreadExecutor domibusQuartzThreadExecutor = new DomibusQuartzThreadExecutor();
            domibusQuartzThreadExecutor.execute(misfireHandler);
            boolean workerSleeping = sleeping.await(2, TimeUnit.SECONDS);
            assertTrue(workerSleeping);
            long started = System.nanoTime();

            DomibusShutdownService service = service(10);
            DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
            boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
            assertTrue(shutdownPrepared);

            long elapsedNanos = System.nanoTime() - started;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            assertTrue(elapsedMillis < 5000,
                    "Pool shutdown must not wait for the misfire interval to elapse");
        } finally {
            SpringContextProvider springContextProvider = new SpringContextProvider();
            springContextProvider.setApplicationContext(previousContext);
            schedulerShutDown.set(true);
            quartzPool.shutdown(false);
        }
    }

    @Test
    void stuckQuartzPoolWorkerCannotAuthorizeTeardownOrExtendTheDeadline() throws Exception {
        CountDownLatch infrastructureEntered = new CountDownLatch(1);
        CountDownLatch releaseInfrastructure = new CountDownLatch(1);
        AtomicBoolean dependenciesDestroyed = new AtomicBoolean();
        SimpleThreadPoolTaskExecutor quartzPool = new SimpleThreadPoolTaskExecutor();
        quartzPool.setThreadCount(1);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.registerBean("quartzPool", SimpleThreadPoolTaskExecutor.class, () -> quartzPool);
            context.registerBean("database", DisposableBean.class, () -> () -> dependenciesDestroyed.set(true));
            context.refresh();
            quartzPool.execute(() -> {
                infrastructureEntered.countDown();
                awaitInfrastructureRelease(releaseInfrastructure);
            });
            try {
                boolean infrastructureStarted = infrastructureEntered.await(2, TimeUnit.SECONDS);
                assertTrue(infrastructureStarted);
                DomibusShutdownService service = service(1);
                DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
                long started = System.nanoTime();

                boolean shutdownPrepared = coordinator.prepareShutdownWithinDeadline();
                assertFalse(shutdownPrepared);

                long elapsedNanos = System.nanoTime() - started;
                long elapsed = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
                assertTrue(elapsed >= 800 && elapsed < 5000, "Pool termination shares the existing application deadline");
                assertTrue(context.isActive());
                assertFalse(dependenciesDestroyed.get());
                assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
            } finally {
                releaseInfrastructure.countDown();
                quartzPool.shutdown(true);
            }
        }
    }

    private void awaitInfrastructureRelease(CountDownLatch release) {
        while (release.getCount() != 0) {
            try {
                release.await();
            } catch (InterruptedException ignored) {
                // Model provider infrastructure that remains blocked after shutdown was requested.
            }
        }
    }
}
