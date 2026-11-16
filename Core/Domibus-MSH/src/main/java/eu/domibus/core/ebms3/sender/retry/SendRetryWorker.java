package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.sender.MessageSenderService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.scheduler.DomibusQuartzJobBean;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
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
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED;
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

    static final int WARN_RETRY_THREADS_THRESHOLD = 32;

    @Autowired
    protected RetryService retryService;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private ConfigurationDAO configurationDAO;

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
            int threads = Math.min(count, configuredThreads);

            if (threads > 1 && (taskExecutor == null || taskExecutor instanceof SimpleThreadPool)) {
                LOG.warn("Retry enqueue is sequential because the configured executor [{}] cannot accept helpers without blocking", taskExecutor == null ? "null" : taskExecutor.getClass().getName());
                threads = 1;
            }
            if (threads > 1 && configuredThreads > WARN_RETRY_THREADS_THRESHOLD) {
                LOG.warn("Configured property [{}] is set to [{}]; high values may increase contention for database connections and JMS sessions", DOMIBUS_MSH_RETRY_THREADS, configuredThreads);
            }

            boolean useLegCache = domibusPropertyProvider.getBooleanProperty(DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
            RetryJobContext.RetryLegCache sharedLegCache = useLegCache ? RetryJobContext.newSharedCache() : null;

            int enqueuedCount;
            if (threads <= 1) {
                enqueuedCount = enqueueSequentially(messagesNotAlreadyQueued, sharedLegCache);
            } else {
                enqueuedCount = enqueueInParallel(messagesNotAlreadyQueued, sharedLegCache, threads);
            }

            LOG.info("[{}]/[{}] messages to retry were enqueued", enqueuedCount, count);
        } catch (Exception e) {
            LOG.error("Error while enqueueing messages.", e);
        }
    }

    protected int enqueueSequentially(List<Long> messageIds, RetryJobContext.RetryLegCache sharedLegCache) {
        RetryJobContext.set(sharedLegCache);
        try {
            int enqueued = 0;
            for (Long messageId : messageIds) {
                if (retryService.enqueueMessage(messageId)) {
                    enqueued++;
                }
            }
            return enqueued;
        } finally {
            RetryJobContext.clear();
        }
    }

    protected int enqueueInParallel(List<Long> messageIds, RetryJobContext.RetryLegCache sharedLegCache, int threads) {
        AtomicInteger nextIndex = new AtomicInteger();
        List<FutureTask<Integer>> helpers = new ArrayList<>(threads - 1);
        Domain domain = domainContextProvider.getCurrentDomain();

        LOG.debug("Using up to [{}] threads to enqueue retry messages", threads);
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
                        return drainMessages(messageIds, nextIndex);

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
            enqueued = drainMessages(messageIds, nextIndex);

        } finally {
            RetryJobContext.clear();

            // signal to helpers that there are no more messages to enqueue
            nextIndex.set(messageIds.size());

            // the coordinator thread waits for all helpers to finish (but doesn't block indefinitely)
            enqueued += awaitHelpers(helpers);
        }

        return enqueued;
    }

    private int drainMessages(List<Long> messageIds, AtomicInteger nextIndex) {
        int enqueued = 0;
        int index;
        while (!Thread.currentThread().isInterrupted() && (index = nextIndex.getAndIncrement()) < messageIds.size()) {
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

        int configuredTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
        int timeoutSeconds = configuredTimeout > 0 ? configuredTimeout : 120; // default 120 seconds if the property is not set or invalid

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);

        // Run any unstarted helpers here so we don't wait for them to get a thread just to return 0.
        // FutureTask.run() does nothing if the helper is already running or has finished.
        helpers.forEach(FutureTask::run);

        int enqueued = 0;
        for (FutureTask<Integer> helper : helpers) {
            try {
                enqueued += helper.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            } catch (TimeoutException | InterruptedException e) {
                for (FutureTask<Integer> h : helpers) {
                    try {
                        h.cancel(true);
                    } catch (SecurityException ex) {
                        LOG.warn("Could not interrupt a retry helper; its current enqueue may still finish", ex);
                    }
                }
                if (e instanceof TimeoutException) {
                    LOG.warn("Retry helpers still running after [{}] seconds; requested cancellation of unfinished helpers", timeoutSeconds);
                    continue; // still check all the other helpers to collect their counts; the current helper may have finished in the meantime, but we don't check its return value again
                }

                Thread.currentThread().interrupt();
                break;
            } catch (CancellationException e) {
                // Cancellation discards this helper's count.
            } catch (ExecutionException e) {
                LOG.error("Unexpected error in retry helper", e.getCause());
            }
        }

        if (helpers.stream().anyMatch(FutureTask::isCancelled)) {
            LOG.warn("At least [{}] messages to retry were enqueued (counts from [{}] cancelled helpers are unavailable)", enqueued, helpers.stream().filter(FutureTask::isCancelled).count());
        }

        return enqueued;
    }

    @Override
    public void setQuartzJobSecurityContext() {
        authUtils.setAuthenticationToSecurityContext("retry_user", "retry_password");
    }
}
