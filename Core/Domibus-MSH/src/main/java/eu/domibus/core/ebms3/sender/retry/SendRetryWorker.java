package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ebms3.sender.MessageSenderService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.scheduler.DomibusQuartzJobBean;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.simpl.SimpleThreadPool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.SchedulingException;
import org.springframework.scheduling.SchedulingTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_THREADS;
import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_TASK_EXECUTOR_BEAN_NAME;

/**
 * Quartz based worker responsible for the periodical execution of {@link MessageSenderService#sendUserMessage(String, int)}
 *
 * @author Christian Koch, Stefan Mueller
 * @since 3.0
 */

@DisallowConcurrentExecution //Only one SenderWorker runs at any time
public class SendRetryWorker extends DomibusQuartzJobBean {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SendRetryWorker.class);

    @Autowired
    protected RetryService retryService;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private ConfigurationDAO configurationDAO;

    @Autowired
    private RetryJobContext retryJobContext;

    @Autowired
    @Qualifier(DOMIBUS_TASK_EXECUTOR_BEAN_NAME)
    private SchedulingTaskExecutor taskExecutor;

    @Override
    protected void executeJob(final JobExecutionContext context, final Domain domain) throws JobExecutionException {
        if (!configurationDAO.configurationExists()) {
            LOG.debug("Missing pMode configuration.");
            return;
        }

        try {
            final List<Long> messagesNotAlreadyQueued = retryService.getMessagesNotAlreadyScheduled();
            final int count = messagesNotAlreadyQueued.size();
            if (count == 0) {
                LOG.debug("No messages to retry found.");
                return;
            }

            LOG.info("Found [{}] messages to retry", count);

            int configuredThreads = domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS);
            int threads = Math.min(count, configuredThreads); // don't use more threads than messages to enqueue

            if (threads > 1 && (taskExecutor == null || taskExecutor instanceof SimpleThreadPool)) {
                LOG.warn("Retry enqueue is sequential because the configured executor [{}] cannot accept helpers without blocking", taskExecutor == null ? "null" : taskExecutor.getClass().getName());
                threads = 1;
            }
            if (threads > 1 && configuredThreads > 32) {
                // Warn if the configured number of threads is high, because it may increase contention for database connections and JMS sessions.
                // It is unlikely in a typical deployment to need more than 4 threads to enqueue messages in parallel; 32 is high enough to warrant a warning.
                LOG.warn("Configured property [{}] is set to [{}]; high values may increase contention for database connections and JMS sessions", DOMIBUS_MSH_RETRY_THREADS, configuredThreads);
            }

            RetryJobContext.RetryLegCache sharedLegCache = retryJobContext.createCache(domain.getCode());
            try {
                int enqueuedCount;
                if (threads <= 1) {
                    enqueuedCount = enqueueSequentially(messagesNotAlreadyQueued, sharedLegCache, shouldStopCondition(context));
                } else {
                    enqueuedCount = enqueueInParallel(messagesNotAlreadyQueued, sharedLegCache, threads, shouldStopCondition(context));
                }

                LOG.info("[{}]/[{}] messages to retry were enqueued", enqueuedCount, count);
            } finally {
                retryJobContext.removeCache(domain.getCode());
            }

        } catch (Exception e) {
            LOG.error("Error while enqueueing messages.", e);
        }
    }

    protected int enqueueSequentially(List<Long> messageIds, RetryJobContext.RetryLegCache sharedLegCache, BooleanSupplier shouldStop) {
        LOG.debug("Enqueueing retry messages sequentially");

        RetryJobContext.set(sharedLegCache);
        try {
            int enqueued = 0;
            for (Long messageId : messageIds) {
                if (shouldStop.getAsBoolean()) {
                    break;
                }

                if (retryService.enqueueMessage(messageId)) {
                    enqueued++;
                }
            }
            return enqueued;
        } finally {
            RetryJobContext.clear();
        }
    }

    protected int enqueueInParallel(List<Long> messageIds, RetryJobContext.RetryLegCache sharedLegCache, int threads, BooleanSupplier shouldStop) {
        LOG.debug("Using up to [{}] threads to enqueue retry messages in parallel", threads);

        AtomicInteger nextIndex = new AtomicInteger();
        List<FutureTask<Integer>> helpers = new ArrayList<>(threads - 1);
        Domain domain = domainContextProvider.getCurrentDomain();

        int enqueued = 0;
        try {
            for (int i = 1; i < threads; i++) {
                // each helper checks whether it should participate, sets up its thread-local context,
                // and then drains IDs from the shared messageIds list

                FutureTask<Integer> helper = new FutureTask<>(() -> {
                    if (nextIndex.get() >= messageIds.size()) {
                        return 0; // no more messages to enqueue
                    }

                    try {
                        LOG.clearCustomKeys();
                        domainContextProvider.setCurrentDomain(domain);
                        setQuartzJobSecurityContext();
                        LOG.putMDC(DomibusLogger.MDC_USER, databaseUtil.getDatabaseUserName());
                        RetryJobContext.set(sharedLegCache);

                        LOG.debug("Helper thread starts draining messages");
                        return drainMessages(messageIds, nextIndex, shouldStop);

                    } finally {
                        RetryJobContext.clear();
                        domainContextProvider.clearCurrentDomain();
                        LOG.clearCustomKeys();
                        authUtils.clearSecurityContext();
                    }
                });
                helpers.add(helper);

                try {
                    taskExecutor.execute(helper);
                } catch (TaskRejectedException | SchedulingException e) {
                    LOG.warn("Could not schedule another retry helper; continuing with available threads", e);
                    break;
                }
            }

            // the coordinator thread also drains messages
            RetryJobContext.set(sharedLegCache);
            enqueued = drainMessages(messageIds, nextIndex, shouldStop);

        } finally {
            RetryJobContext.clear();

            // signal to helpers that there are no more messages to enqueue
            nextIndex.set(messageIds.size());

            // the coordinator thread waits for all helpers to finish (but doesn't block indefinitely)
            enqueued += awaitHelpers(helpers);
        }

        return enqueued;
    }

    private int drainMessages(List<Long> messageIds, AtomicInteger nextIndex, BooleanSupplier shouldStop) {
        int enqueued = 0;
        int index;
        while (!Thread.currentThread().isInterrupted() && (index = nextIndex.getAndIncrement()) < messageIds.size()) {
            if (shouldStop.getAsBoolean()) {
                nextIndex.set(messageIds.size());
                break;
            }

            Long messageId = messageIds.get(index);
            try {
                if (retryService.enqueueMessage(messageId)) {
                    enqueued++;
                }
            } catch (RuntimeException e) {
                LOG.error("Could not enqueue message with entityId [{}]", messageId, e);
            }
        }
        return enqueued;
    }

    private int awaitHelpers(List<FutureTask<Integer>> helpers) {

        int timeoutSeconds = domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);

        // Run any unstarted helpers here so we don't wait for them to get a thread just to return 0.
        // FutureTask.run() does nothing if the helper is already running or has finished.
        helpers.forEach(FutureTask::run);

        int enqueued = 0;
        for (FutureTask<Integer> helper : helpers) {
            try {
                enqueued += helper.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                cancelHelpers(helpers);
                Thread.currentThread().interrupt(); // propagate the interrupt to the coordinator thread so it can be handled by the scheduler
                break;
            } catch (TimeoutException e) {
                cancelHelpers(helpers);
                LOG.warn("Retry helper threads still running after [{}] seconds; requested cancellation of unfinished helpers", timeoutSeconds);
                LOG.debug("TimeoutException details:", e);
                continue; // still check all the other helpers to collect their counts; the current helper may have finished in the meantime, but we don't check its return value again
            } catch (CancellationException e) {
                // Cancellation discards this helper's count.
                LOG.trace("Retry helper was cancelled before finishing; its count is unavailable", e);
            } catch (ExecutionException e) {
                LOG.error("Unexpected error in retry helper", e);
            }
        }

        if (helpers.stream().anyMatch(FutureTask::isCancelled)) {
            LOG.warn("At least [{}] messages to retry were enqueued (counts from [{}] cancelled helper threads are unavailable)", enqueued, helpers.stream().filter(FutureTask::isCancelled).count());
        }

        return enqueued;
    }

    private void cancelHelpers(List<FutureTask<Integer>> helpers) {
        for (FutureTask<Integer> helper : helpers) {
            try {
                helper.cancel(true);
            } catch (SecurityException e) {
                LOG.warn("Could not interrupt a retry helper; its current enqueue may still finish", e);
            }
        }
    }

    @Override
    public void setQuartzJobSecurityContext() {
        authUtils.setAuthenticationToSecurityContext("retry_user", "retry_password");
    }
}
