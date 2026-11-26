package eu.domibus.core.ebms3.sender.retry;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.pmode.ConfigurationDAO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.SchedulingException;
import org.springframework.scheduling.SchedulingTaskExecutor;
import org.springframework.scheduling.concurrent.ConcurrentTaskExecutor;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_THREADS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SendRetryWorkerTest {

    public static final long MESSAGE_ID_1 = 123;
    public static final long MESSAGE_ID_2 = 456;
    public static final long MESSAGE_ID_3 = 789;

    private static final List<Long> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @InjectMocks
    SendRetryWorker sendRetryWorker;

    @Mock
    RetryService retryService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    SchedulingTaskExecutor taskExecutor;

    @Mock
    AuthUtils authUtils;

    @Mock
    DomainService domainService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DatabaseUtil databaseUtil;

    @Mock
    ConfigurationDAO configurationDAO;

    @Mock
    DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws Exception {
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).getMessagesNotAlreadyScheduled();
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verifyNoMoreInteractions(retryService);
        verifyNoInteractions(taskExecutor);
    }

    @Test
    public void executeJobStopsSequentialEnqueueWhenSchedulerStops(@Mock JobExecutionContext context,
                                                                   @Mock JobDetail jobDetail,
                                                                   @Mock Domain domain) throws Exception {
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true, false);
        when(context.getJobDetail()).thenReturn(jobDetail);
        when(jobDetail.getKey()).thenReturn(JobKey.jobKey("retryWorkerJob", "DEFAULT"));
        when(retryService.enqueueMessage(MESSAGE_ID_1)).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService, never()).enqueueMessage(MESSAGE_ID_2);
        verify(retryService, never()).enqueueMessage(MESSAGE_ID_3);
    }

    @Test
    @Timeout(10)
    public void quartzDrainsBatchWhenItHoldsTheOnlyExecutorThread(@Mock JobExecutionContext context,
                                                                  @Mock Domain domain) throws Exception {
        ThreadPoolExecutor sharedPool = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(sharedPool));
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            Future<Integer> quartz = sharedPool.submit(() -> sendRetryWorker.enqueueInParallel(context, QUEUED_MESSAGEIDS, 3));
            assertEquals(3, quartz.get(3, TimeUnit.SECONDS).intValue());
            // This runs after both queued helpers get their turn on the pool.
            assertEquals(0, sharedPool.submit(() -> sharedPool.getQueue().size()).get(3, TimeUnit.SECONDS).intValue());

            verify(domainContextProvider).getCurrentDomain();
            verifyNoMoreInteractions(domainContextProvider);
            verifyNoInteractions(authUtils);
            verify(retryService).enqueueMessage(MESSAGE_ID_1);
            verify(retryService).enqueueMessage(MESSAGE_ID_2);
            verify(retryService).enqueueMessage(MESSAGE_ID_3);
            verifyNoMoreInteractions(retryService);
        } finally {
            // Let a queued helper finish even if a regression leaves Quartz stuck in get().
            sharedPool.setMaximumPoolSize(2);
            sharedPool.setCorePoolSize(2);
            sharedPool.shutdown();
        }
    }

    @Test
    @Timeout(5)
    public void queuedHelperExitsAfterSchedulingFailureWithoutReprocessingIds(@Mock JobExecutionContext context) {
        AtomicReference<Runnable> queued = new AtomicReference<>();
        doAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            if (!queued.compareAndSet(null, task)) {
                throw new SchedulingException("second submission failed");
            }
            return null;
        }).when(taskExecutor).execute(any(Runnable.class));
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        assertEquals(3, sendRetryWorker.enqueueInParallel(context, QUEUED_MESSAGEIDS, 3));
        queued.get().run();

        verify(taskExecutor, times(2)).execute(any(Runnable.class));
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verifyNoMoreInteractions(retryService);
    }

    @Test
    @Timeout(15)
    public void timeoutReturnsBeforeCancelledHelpersFinishTheirTransactions(@Mock JobExecutionContext context,
                                                                            @Mock Domain domain) throws Exception {
        List<Long> messageIds = Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L);
        Set<Long> attempted = ConcurrentHashMap.newKeySet();
        Set<Thread> helpersWithOneSuccess = ConcurrentHashMap.newKeySet();
        AtomicInteger helperSuccesses = new AtomicInteger();
        AtomicReference<Thread> quartz = new AtomicReference<>();
        AtomicReference<Thread> abortingHelper = new AtomicReference<>();
        CountDownLatch helpersInTransaction = new CountDownLatch(2);
        CountDownLatch helpersInterrupted = new CountDownLatch(2);
        CountDownLatch finishTransactions = new CountDownLatch(1);
        Logger logger = (Logger) LoggerFactory.getLogger(SendRetryWorker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS)).thenReturn(1);
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
            when(retryService.enqueueMessage(anyLong())).thenAnswer(invocation -> {
                long id = invocation.getArgument(0);
                assertTrue(attempted.add(id));
                Thread worker = Thread.currentThread();
                if (worker == quartz.get()) {
                    assertTrue(helpersInTransaction.await(5, TimeUnit.SECONDS));
                    return true;
                }
                if (helpersWithOneSuccess.add(worker)) {
                    helperSuccesses.incrementAndGet();
                    return true; // Each helper has already committed one message when the timeout fires.
                }
                abortingHelper.compareAndSet(null, worker);
                helpersInTransaction.countDown();
                try {
                    finishTransactions.await();
                    throw new AssertionError("Helper did not receive a cancellation interrupt");
                } catch (InterruptedException cancelled) {
                    helpersInterrupted.countDown();
                    finishTransactions.await();
                    if (worker == abortingHelper.get()) {
                        throw new IllegalStateException("Transaction aborted on interrupt");
                    }
                    helperSuccesses.incrementAndGet();
                    return true; // This simulated transaction commits despite the interrupt.
                }
            });

            Future<Integer> caller = pool.submit(() -> {
                quartz.set(Thread.currentThread());
                return sendRetryWorker.enqueueInParallel(context, messageIds, 3);
            });
            assertTrue(helpersInTransaction.await(5, TimeUnit.SECONDS));
            assertTrue(helpersInterrupted.await(5, TimeUnit.SECONDS), "Both helpers should receive the cancellation request");
            assertEquals(2, caller.get(5, TimeUnit.SECONDS).intValue(), "Only Quartz's two successes have a confirmed count");
            assertEquals(2, helperSuccesses.get(), "Both helpers still have an enqueue in progress");

            finishTransactions.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS), "Helpers should finish and clear their context");
            assertEquals(3, helperSuccesses.get(), "Both cancelled helpers committed work before exiting");
            assertEquals(new HashSet<>(messageIds), attempted);
            assertEquals(1L, appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("Retry helper threads still running after [1] seconds"))
                    .count(), "The shared timeout should produce one cancellation warning");
            assertEquals(1L, appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("counts from [2] cancelled helper threads are unavailable"))
                    .count());

            verify(domibusPropertyProvider).getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
            verify(domainContextProvider).getCurrentDomain();
            verify(domainContextProvider, times(2)).setCurrentDomain(domain);
            verify(domainContextProvider, times(2)).clearCurrentDomain();
            verifyNoMoreInteractions(domainContextProvider);
            verify(authUtils, times(2)).setAuthenticationToSecurityContext("retry_user", "retry_password");
            verify(authUtils, times(2)).clearSecurityContext();
            verifyNoMoreInteractions(authUtils);
        } finally {
            finishTransactions.countDown();
            pool.shutdownNow();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @Timeout(15)
    public void interruptedCallerCancelsUnfinishedHelpersAndRestoresInterrupt(@Mock JobExecutionContext context) throws Exception {
        CountDownLatch helpersEnqueuing = new CountDownLatch(2);
        CountDownLatch callerAwaitingHelpers = new CountDownLatch(1);
        CountDownLatch helpersInterrupted = new CountDownLatch(2);
        CountDownLatch releaseHelpers = new CountDownLatch(1);
        AtomicReference<Thread> quartz = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS)).thenAnswer(invocation -> {
                callerAwaitingHelpers.countDown();
                return 60;
            });
            when(retryService.enqueueMessage(anyLong())).thenAnswer(invocation -> {
                if (Thread.currentThread() == quartz.get()) {
                    assertTrue(helpersEnqueuing.await(5, TimeUnit.SECONDS));
                } else {
                    helpersEnqueuing.countDown();
                    try {
                        releaseHelpers.await();
                    } catch (InterruptedException cancelled) {
                        helpersInterrupted.countDown();
                        releaseHelpers.await();
                    }
                }
                return true;
            });

            Future<Boolean> caller = pool.submit(() -> {
                quartz.set(Thread.currentThread());
                int enqueued = sendRetryWorker.enqueueInParallel(context, QUEUED_MESSAGEIDS, 3);
                assertEquals(1, enqueued, "Only the coordinator has completed an enqueue");
                return Thread.currentThread().isInterrupted();
            });

            assertTrue(callerAwaitingHelpers.await(5, TimeUnit.SECONDS));
            quartz.get().interrupt();
            assertTrue(helpersInterrupted.await(5, TimeUnit.SECONDS), "Both helpers should receive cancellation");
            assertTrue(caller.get(5, TimeUnit.SECONDS), "Quartz should return with its interrupt restored while both helpers are blocked");
        } finally {
            releaseHelpers.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(10)
    public void enqueueInParallelStopsWhenSchedulerStops(@Mock JobExecutionContext context,
                                                         @Mock JobDetail jobDetail,
                                                         @Mock Domain domain) throws Exception {
        List<Long> messageIds = Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L);
        AtomicInteger checks = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS)).thenReturn(10);
            when(context.getJobDetail()).thenReturn(jobDetail);
            when(jobDetail.getKey()).thenReturn(JobKey.jobKey("retryWorkerJob", "DEFAULT"));
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenAnswer(invocation -> checks.incrementAndGet() == 1);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            int enqueued = sendRetryWorker.enqueueInParallel(context, messageIds, 2);

            assertEquals(1, enqueued);
            verify(retryService, times(1)).enqueueMessage(anyLong());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void executeJobFallsBackToSequentialWhenExecutorIsSimpleThreadPool(@Mock JobExecutionContext context,
                                                                              @Mock Domain domain,
                                                                              @Mock SimpleThreadPoolTaskExecutor simpleThreadPoolTaskExecutor) throws Exception {
        ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", simpleThreadPoolTaskExecutor);

        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(3);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).getMessagesNotAlreadyScheduled();
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verifyNoMoreInteractions(retryService);
        verifyNoInteractions(simpleThreadPoolTaskExecutor);
    }

    @Test
    public void executeJobLogsWarningWhenConfiguredThreadsExceedsThreshold(@Mock JobExecutionContext context,
                                                                           @Mock Domain domain) throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(SendRetryWorker.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        try {
            when(configurationDAO.configurationExists()).thenReturn(true);
            when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(100);
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            sendRetryWorker.executeJob(context, domain);

            verify(taskExecutor, times(2)).execute(any(Runnable.class));
            assertTrue(listAppender.list.stream().anyMatch(event ->
                    event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains(DOMIBUS_MSH_RETRY_THREADS)));
        } finally {
            logger.detachAppender(listAppender);
            listAppender.stop();
        }
    }

    @Test
    public void setQuartzJobSecurityContext() {
        sendRetryWorker.setQuartzJobSecurityContext();

        verify(authUtils).setAuthenticationToSecurityContext("retry_user", "retry_password");
        verifyNoMoreInteractions(authUtils);
    }
}
