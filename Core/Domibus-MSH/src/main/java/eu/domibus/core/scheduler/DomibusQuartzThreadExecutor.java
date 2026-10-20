package eu.domibus.core.scheduler;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.spi.ThreadExecutor;
import org.springframework.core.task.TaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME;

public class DomibusQuartzThreadExecutor implements ThreadExecutor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusQuartzThreadExecutor.class);

    /** Pool threads running Quartz's scheduler, misfire or cluster loops; registered once per loop lifetime. */
    private static final Set<Thread> QUARTZ_INFRASTRUCTURE_THREADS = ConcurrentHashMap.newKeySet();

    /** Registered before submission so shutdown also waits for infrastructure loops not yet running. */
    private static final Set<CountDownLatch> QUARTZ_INFRASTRUCTURE_COMPLETIONS = ConcurrentHashMap.newKeySet();

    public void execute(Thread thread) {
        LOG.debug("Executing Quartz thread [{}]", thread);
        TaskExecutor taskExecutor = SpringContextProvider.getApplicationContext().getBean(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME, TaskExecutor.class);
        CountDownLatch completion = new CountDownLatch(1);
        QUARTZ_INFRASTRUCTURE_COMPLETIONS.add(completion);
        // Quartz interrupts and joins the Thread object it created, which never starts here.
        // Remember the worker that runs it so shutdown can wake a loop sleeping out its misfire or cluster interval.
        try {
            taskExecutor.execute(() -> {
                Thread quartzInfrastructureThread = Thread.currentThread();
                QUARTZ_INFRASTRUCTURE_THREADS.add(quartzInfrastructureThread);
                try {
                    thread.run();
                } finally {
                    QUARTZ_INFRASTRUCTURE_THREADS.remove(quartzInfrastructureThread);
                    completion.countDown();
                    QUARTZ_INFRASTRUCTURE_COMPLETIONS.remove(completion);
                }
            });
        } catch (RuntimeException | Error ex) {
            completion.countDown();
            QUARTZ_INFRASTRUCTURE_COMPLETIONS.remove(completion);
            throw ex;
        }
    }

    /** Wakes Quartz infrastructure loops after scheduler shutdown so they can observe their stop flags. */
    public static void interruptQuartzInfrastructureThreads() {
        QUARTZ_INFRASTRUCTURE_THREADS.forEach(Thread::interrupt);
    }

    /**
     * Waits for the actual Quartz loops to finish without closing the shared long-running pool.
     * Scheduler creation and reconfiguration must have finished before shutdown takes this snapshot.
     * Only infrastructure loop lifetimes are tracked; individual jobs and messages are not tracked.
     */
    public static void awaitQuartzInfrastructureThreads(long timeoutMillis) throws InterruptedException, TimeoutException {
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        List<CountDownLatch> completions = new ArrayList<>(QUARTZ_INFRASTRUCTURE_COMPLETIONS);
        for (CountDownLatch completion : completions) {
            long remainingNanos = Math.max(0, deadlineNanos - System.nanoTime());
            boolean completed = completion.await(remainingNanos, TimeUnit.NANOSECONDS);
            if (!completed) {
                throw new TimeoutException("Quartz infrastructure did not finish within the application deadline");
            }
        }
    }

    public void initialize() {
        //nothing to initialize
    }


}
