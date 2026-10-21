package eu.domibus.core.shutdown;

import eu.domibus.core.scheduler.DomibusQuartzThreadExecutor;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.Scheduler;
import org.springframework.context.ApplicationContext;
import org.springframework.jms.listener.AbstractJmsListeningContainer;
import org.springframework.jms.listener.MessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Coordinates graceful Tomcat shutdown. Requests JMS listener stop and Quartz standby at the start,
 * then allows accepted work a fixed, best-effort grace period before shutting down executors
 * and completing scheduler shutdown. Completion of every request or custom plugin task is not tracked or guaranteed.
 * <p>
 * Collects existing listeners and schedulers once. Configuration changes that create, remove or replace
 * resources must finish before shutdown begins and must not run during shutdown.
 * Stopping listeners and schedulers can block. These operations run on separate shutdown threads
 * so one blocked operation does not prevent other resources from receiving stop requests.
 * <p>
 * One shared deadline limits how long Tomcat waits; it does not forcibly terminate blocked operations.
 * If shutdown preparation fails or times out, dependencies and logging remain available.
 * An external process supervisor must enforce the final JVM termination timeout.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class DomibusShutdownCoordinator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusShutdownCoordinator.class);

    public enum Outcome {
        COMPLETED, TIMED_OUT, FAILED
    }

    private final ApplicationContext applicationContext;

    private final DomibusShutdownService domibusShutdownService;

    private final DomibusShutdownResources domibusShutdownResources;

    private volatile Outcome outcome = Outcome.COMPLETED;

    private FutureTask<Boolean> preparation;

    public DomibusShutdownCoordinator(ApplicationContext applicationContext, DomibusShutdownService domibusShutdownService) {
        this.applicationContext = applicationContext;
        this.domibusShutdownService = domibusShutdownService;
        this.domibusShutdownResources = new DomibusShutdownResources(applicationContext);
    }

    public boolean isEnabled() {
        return domibusShutdownService.isEnabled();
    }

    public void beginShutdown() {
        if (isEnabled()) {
            startPreparation();
        }
    }

    public Outcome getOutcome() {
        return outcome;
    }

    /**
     * Shared by Tomcat's early lifecycle callback and the later Spring context listener, which wait on the
     * same preparation. The timed wait bounds preparation, including its provider calls and phase logs.
     */
    public boolean prepareShutdownWithinDeadline() {
        if (!isEnabled()) {
            LOG.debug("Skipping coordinated shutdown preparation because it is disabled for this application server");
            return true;
        }
        FutureTask<Boolean> task = startPreparation();
        if (!awaitWithinDeadline(task)) {
            return false;
        }
        if (domibusShutdownService.remainingMillis() == 0) {
            deadlineExpired();
            return false;
        }
        return true;
    }

    /**
     * Runs preparation on a separate thread so Tomcat's server callback can start it without waiting.
     * The service callback waits before connectors pause, and the context callback checks the same task
     * before servlet destruction. Both use the remaining shutdown budget. Synchronization ensures
     * repeated callbacks share one worker and result.
     * <p>
     * The worker is a daemon thread, so it cannot by itself keep the JVM alive if preparation gets stuck.
     * The timed future wait limits the caller's wait; daemon status does not enforce that deadline or
     * guarantee completion. JVM exit can abandon preparation that is still running.
     */
    private synchronized FutureTask<Boolean> startPreparation() {
        domibusShutdownService.beginShutdown();
        if (preparation == null) {
            preparation = new FutureTask<>(this::prepareResourcesForShutdown);
            startDaemonThread("domibus-shutdown-prepare", preparation);
        }
        return preparation;
    }

    /**
     * Starts final application and logging teardown on a daemon and bounds the caller's wait.
     * The worker may continue after timeout; Tomcat can release its classloader before it finishes.
     */
    public void runTeardownAndAwaitWithinDeadline(Runnable teardown) {
        FutureTask<Boolean> task = new FutureTask<>(() -> {
            teardown.run();
            // Classify completion at the teardown boundary; printing the result must not change it.
            if (domibusShutdownService.remainingMillis() == 0) {
                recordTimeout();
            }
            printOutcome();
        }, true);
        startDaemonThread("domibus-shutdown", task);
        awaitWithinDeadline(task);
    }

    /** Stops intake, allows the fixed grace period and joins managed resources before dependency teardown. */
    private boolean prepareResourcesForShutdown() {
        long remainingMillis = domibusShutdownService.remainingMillis();
        LOG.warn("Domibus shutdown phase [STOPPING_INTAKE], gracePeriodSeconds [{}], timeoutSeconds [{}], remainingMillis [{}]",
                domibusShutdownService.getGracePeriodSeconds(), domibusShutdownService.getTimeoutSeconds(),
                remainingMillis);
        ExecutorService executorService = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "domibus-shutdown-control");
            thread.setDaemon(true);
            return thread;
        });
        try {
            IntakeShutdown intakeShutdown = startIntakeShutdown(executorService);
            List<ThreadPoolTaskExecutor> executors = domibusShutdownResources.getTaskExecutors();
            waitForGracePeriod();
            remainingMillis = domibusShutdownService.remainingMillis();
            LOG.warn("Domibus shutdown phase [STOPPING], grace period finished; starting managed resource cleanup. " +
                            "Remaining budget for cleanup and logging shutdown: remainingMillis [{}]. Accepted work completion is not tracked",
                    remainingMillis);
            boolean resourcesStopped = stopProcessingInfrastructure(executorService, intakeShutdown, executors);
            if (!resourcesStopped || outcome != Outcome.COMPLETED) {
                LOG.error("Domibus managed resource shutdown is incomplete; keeping dependencies and logging available. " +
                        "Whole-server shutdown diagnostics will be reported by the Tomcat watchdog; " +
                        "the process supervisor must enforce the external termination timeout");
                return false;
            }
            if (domibusShutdownService.remainingMillis() == 0) {
                recordTimeout();
            }
            if (outcome != Outcome.COMPLETED) {
                LOG.warn("Skipping application teardown after managed resource cleanup because shutdown outcome is [{}]; keeping dependencies and logging available", outcome);
                return false;
            }
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            recordTimeout();
            LOG.error("Interrupted while coordinating Domibus shutdown", ex);
            return false;
        } catch (RuntimeException ex) {
            recordFailure();
            LOG.error("Could not coordinate Domibus shutdown", ex);
            return false;
        } finally {
            executorService.shutdownNow();
        }
    }

    /** Collects existing listeners and schedulers once and immediately submits their intake shutdown actions. */
    private IntakeShutdown startIntakeShutdown(ExecutorService executorService) {
        List<Future<?>> intakeStops = new ArrayList<>();

        // Resource collection removes duplicates shared by Spring beans and domain/plugin initialization.
        // Submit listener stop and scheduler standby now; the executor can run them before this method returns.
        List<MessageListenerContainer> listeners = domibusShutdownResources.getListenerContainersForShutdown();
        List<Future<?>> listenerStops = requestListenerStop(executorService, listeners);
        intakeStops.addAll(listenerStops);
        List<Scheduler> schedulers = domibusShutdownResources.getSchedulersForShutdown();
        List<Future<?>> schedulerStops = requestSchedulerStandby(executorService, schedulers);
        intakeStops.addAll(schedulerStops);

        // Retain the futures for these already-submitted actions so cleanup can wait for completion after the grace period.
        return new IntakeShutdown(intakeStops, listeners, schedulers);
    }

    /** Sleeps for the grace time remaining since the first shutdown signal, without checking individual work completion. */
    private void waitForGracePeriod() throws InterruptedException {
        long gracePeriodRemainingMillis = domibusShutdownService.gracePeriodRemainingMillis();
        long remainingMillis = domibusShutdownService.remainingMillis();
        LOG.warn("Domibus shutdown phase [DRAINING], gracePeriodRemainingMillis [{}], remainingMillis [{}]. " +
                        "Waiting for accepted work on a best-effort basis",
                gracePeriodRemainingMillis, remainingMillis);
        // Time spent writing the phase log is part of the grace period too.
        gracePeriodRemainingMillis = domibusShutdownService.gracePeriodRemainingMillis();
        TimeUnit.MILLISECONDS.sleep(gracePeriodRemainingMillis);
    }

    /** Reports application teardown completion before logging itself is stopped. */
    public void logTeardownComplete() {
        long remainingMillis = domibusShutdownService.remainingMillis();
        LOG.warn("Domibus shutdown phase [STOPPED], managed resource teardown completed, remainingMillis [{}]", remainingMillis);
    }

    public void teardownFailed(Throwable cause) {
        recordFailure();
        LOG.error("Domibus application teardown failed", cause);
    }

    /** The final line goes to the console: it is printed after logging has stopped, or by a container thread that must not block on a stalled logging queue. */
    public void printOutcome() {
        long elapsedMillis = domibusShutdownService.elapsedMillis();
        System.err.println("Domibus shutdown result: outcome [" + outcome
                + "], elapsedMillis [" + elapsedMillis
                + "], workCompletion [NOT_TRACKED]");
    }

    private void deadlineExpired() {
        recordTimeout();
        System.err.println("WARN: Domibus shutdown deadline expired; cleanup may still be running. "
                + "The process supervisor must enforce final termination if the JVM does not exit.");
        printOutcome();
    }

    /** Synchronizes shutdown-only result updates so a concurrent provider failure cannot overwrite a timeout. */
    private synchronized void recordTimeout() {
        outcome = Outcome.TIMED_OUT;
    }

    /** Uses the same shutdown-only lock as timeout recording; timeout takes precedence over failure. */
    private synchronized void recordFailure() {
        if (outcome == Outcome.COMPLETED) {
            outcome = Outcome.FAILED;
        }
    }

    private void startDaemonThread(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        // A blocked shutdown worker must not keep the JVM alive on its own; the caller's timed wait enforces its budget.
        thread.setDaemon(true);
        thread.setContextClassLoader(applicationContext.getClassLoader());
        thread.start();
    }

    private boolean awaitWithinDeadline(Future<Boolean> task) {
        try {
            long remainingMillis = domibusShutdownService.remainingMillis();
            boolean completed = task.get(remainingMillis, TimeUnit.MILLISECONDS);
            if (!completed) {
                printOutcome();
            }
            return completed;
        } catch (TimeoutException ex) {
            deadlineExpired();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            recordTimeout();
            long remainingMillis = domibusShutdownService.remainingMillis();
            System.err.println("Domibus shutdown wait was interrupted before completion; remainingMillis ["
                    + remainingMillis + "]");
            ex.printStackTrace(System.err);
            printOutcome();
        } catch (ExecutionException ex) {
            // Reported by the container thread, outside the bounded worker: bypass a possibly stalled logging pipeline.
            recordFailure();
            System.err.println("Domibus shutdown step failed: " + ex.getCause());
            ex.getCause().printStackTrace(System.err);
            printOutcome();
        }
        return false;
    }

    /** Stops new deliveries without invoking DMLC shutdown, which can interrupt accepted work after its receive timeout. */
    private List<Future<?>> requestListenerStop(ExecutorService executorService, List<MessageListenerContainer> listeners) {
        List<Future<?>> stops = new ArrayList<>();
        for (MessageListenerContainer listener : listeners) {
            Future<?> listenerStop = submitShutdownAction(executorService, "listener stop", listener::stop);
            stops.add(listenerStop);
        }
        return stops;
    }

    /** Submits standby for each scheduler in the deduplicated snapshot so it stops acquiring new triggers. */
    private List<Future<?>> requestSchedulerStandby(ExecutorService executorService, List<Scheduler> schedulers) {
        List<Future<?>> stops = new ArrayList<>();
        for (Scheduler scheduler : schedulers) {
            Future<?> schedulerStop = submitShutdownAction(executorService, "scheduler standby", scheduler::standby);
            stops.add(schedulerStop);
        }
        return stops;
    }

    /**
     * Completes managed resource shutdown after the grace period:
     * <ol>
     *     <li>Submit listener shutdown and scheduler shutdown, then await these and the earlier intake stops.</li>
     *     <li>Wake and await Quartz infrastructure loops so they cannot hand another job to an executor.</li>
     *     <li>Close ordinary executors and wait for their queued tasks and Domibus Quartz jobs to finish.</li>
     *     <li>Stop the remaining SimpleThreadPool executors, including the MSH/CXF pool.</li>
     *     <li>Shut down the long-running pool last, after the other pools have finished submitting work.</li>
     * </ol>
     * Domibus Quartz jobs use an external executor: scheduler shutdown alone does not wait for those jobs.
     * All waits share the application deadline. A failure or timeout retains dependencies and logging;
     * on timeout, remaining ordinary executor tasks are interrupted and queued futures are cancelled.
     *
     * @return true if the managed shutdown operations completed successfully within the allowed waits
     * @throws InterruptedException if interrupted while waiting for resource termination
     */
    private boolean stopProcessingInfrastructure(ExecutorService executorService, IntakeShutdown intakeShutdown,
                                                 List<ThreadPoolTaskExecutor> executors) throws InterruptedException {
        List<Future<?>> processingStops = new ArrayList<>(intakeShutdown.intakeStops());
        // DMLC shutdown can interrupt listeners; only request it after the full grace period.
        for (MessageListenerContainer listener : intakeShutdown.listeners()) {
            if (listener instanceof AbstractJmsListeningContainer) {
                Future<?> listenerStop = submitShutdownAction(executorService, "listener shutdown",
                        ((AbstractJmsListeningContainer) listener)::shutdown);
                processingStops.add(listenerStop);
            }
        }
        for (Scheduler scheduler : intakeShutdown.schedulers()) {
            Future<?> schedulerStop = submitShutdownAction(executorService, "scheduler shutdown", () -> scheduler.shutdown(true));
            processingStops.add(schedulerStop);
        }
        SimpleThreadPoolTaskExecutor longRunningTaskExecutor = domibusShutdownResources.getLongRunningTaskExecutor();
        try {
            // All providers receive their stop request before we wait for any of them.
            awaitShutdownActions(processingStops);
            if (outcome != Outcome.COMPLETED) {
                LOG.warn("Skipping executor shutdown because listener or scheduler shutdown outcome is [{}]; keeping dependencies available", outcome);
                return false;
            }
            // Quartz joins its own unstarted Thread objects. Wait for the actual loops before closing
            // the ordinary executor, including when grace is zero or a job handoff was already in progress.
            DomibusQuartzThreadExecutor.interruptQuartzInfrastructureThreads();
            long remainingMillis = domibusShutdownService.remainingMillis();
            DomibusQuartzThreadExecutor.awaitQuartzInfrastructureThreads(remainingMillis);
            for (ThreadPoolTaskExecutor executor : executors) {
                executor.getThreadPoolExecutor().shutdown();
            }
            awaitExecutorTermination(executors);
            stopRemainingSimpleTaskExecutors(executorService, longRunningTaskExecutor);
            // Keep this shared pool open while ordinary and MSH tasks can still submit long-running work.
            awaitLongRunningExecutorShutdown(executorService, longRunningTaskExecutor);
        } catch (TimeoutException ex) {
            recordTimeout();
            cancelExecutorTasks(executors);
            LOG.error("Domibus managed resources did not stop within the application deadline; keeping dependencies available", ex);
            return false;
        }
        if (outcome != Outcome.COMPLETED) {
            LOG.warn("Executor shutdown did not complete successfully; outcome [{}]; keeping dependencies available", outcome);
            return false;
        }
        return true;
    }

    /** Shuts down the shared long-running pool once its producers have finished. */
    private void awaitLongRunningExecutorShutdown(ExecutorService executorService, SimpleThreadPoolTaskExecutor longRunningTaskExecutor)
            throws InterruptedException, TimeoutException {
        if (longRunningTaskExecutor == null) {
            LOG.debug("Skipping long-running pool shutdown because no such executor is registered");
            return;
        }
        Future<?> poolStop = submitShutdownAction(executorService, "long-running executor shutdown", () -> longRunningTaskExecutor.shutdown(true));
        List<Future<?>> poolStops = List.of(poolStop);
        awaitShutdownActions(poolStops);
    }

    /** Stops the other SimpleThreadPool executors (including MSH/CXF) after ordinary tasks and Quartz jobs finish. */
    private void stopRemainingSimpleTaskExecutors(ExecutorService executorService, SimpleThreadPoolTaskExecutor longRunningTaskExecutor)
            throws InterruptedException, TimeoutException {
        List<Future<?>> poolStops = new ArrayList<>();
        List<SimpleThreadPoolTaskExecutor> taskExecutors = domibusShutdownResources.getRemainingSimpleTaskExecutors(longRunningTaskExecutor);
        for (SimpleThreadPoolTaskExecutor executor : taskExecutors) {
            Future<?> poolStop = submitShutdownAction(executorService, "MSH or additional SimpleThreadPool executor shutdown", () -> executor.shutdown(true));
            poolStops.add(poolStop);
        }
        awaitShutdownActions(poolStops);
    }

    /** Waits for each executor using the shared deadline; earlier waits consume the budget available to later ones. */
    private void awaitExecutorTermination(List<ThreadPoolTaskExecutor> executors) throws InterruptedException, TimeoutException {
        for (ThreadPoolTaskExecutor executor : executors) {
            long remainingMillis = domibusShutdownService.remainingMillis();
            boolean terminated = executor.getThreadPoolExecutor().awaitTermination(remainingMillis, TimeUnit.MILLISECONDS);
            if (!terminated) {
                throw new TimeoutException("Domibus executor did not terminate within the application deadline");
            }
        }
    }

    private void cancelExecutorTasks(List<ThreadPoolTaskExecutor> executors) {
        for (ThreadPoolTaskExecutor executor : executors) {
            List<Runnable> queuedTasks = executor.getThreadPoolExecutor().shutdownNow();
            for (Runnable task : queuedTasks) {
                if (task instanceof Future<?>) {
                    ((Future<?>) task).cancel(false);
                }
            }
            LOG.warn("Domibus executor shutdown deadline expired; requested interruption and removed [{}] queued tasks", queuedTasks.size());
        }
    }

    private Future<?> submitShutdownAction(ExecutorService executorService, String description, ShutdownAction action) {
        return executorService.submit(() -> {
            try {
                action.run();
            } catch (Throwable ex) {
                recordFailure();
                LOG.error("Domibus shutdown operation [{}] failed", description, ex);
            }
        });
    }

    /**
     * Waits for already-submitted shutdown actions, recalculating the shared remaining budget before each wait.
     * Failed actions are recorded in the outcome while the other actions are allowed to finish.
     */
    private void awaitShutdownActions(List<Future<?>> futures) throws InterruptedException, TimeoutException {
        for (Future<?> future : futures) {
            long remainingMillis = domibusShutdownService.remainingMillis();
            try {
                future.get(remainingMillis, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | CancellationException ex) {
                recordFailure();
                LOG.error("Domibus shutdown action did not complete successfully; keeping dependencies available", ex);
            }
        }
    }

    /** Carries submitted intake actions and the resource snapshots into cleanup after the grace period. */
    private record IntakeShutdown(List<Future<?>> intakeStops, List<MessageListenerContainer> listeners, List<Scheduler> schedulers) {
    }

    private interface ShutdownAction {

        void run() throws Exception;
    }
}
