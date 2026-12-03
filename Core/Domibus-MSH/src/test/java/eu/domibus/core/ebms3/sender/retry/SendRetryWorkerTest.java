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

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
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
    RetryJobContext retryJobContext;

    @Mock
    DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws Exception {
        RetryJobContext.RetryLegCache cache = new RetryJobContext.RetryLegCache();

        when(domain.getCode()).thenReturn("default");
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(retryJobContext.createCache("default")).thenReturn(cache);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).getMessagesNotAlreadyScheduled();
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verify(retryJobContext).removeCache("default");
        verifyNoMoreInteractions(retryService);
        verifyNoInteractions(taskExecutor);
    }

    @Test
    public void executeJobStopsSequentialEnqueueWhenSchedulerStops(@Mock JobExecutionContext context,
                                                                   @Mock JobDetail jobDetail,
                                                                   @Mock Domain domain) throws Exception {
        RetryJobContext.RetryLegCache cache = new RetryJobContext.RetryLegCache();

        when(domain.getCode()).thenReturn("default");
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(retryJobContext.createCache("default")).thenReturn(cache);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true, false);
        when(context.getJobDetail()).thenReturn(jobDetail);
        when(jobDetail.getKey()).thenReturn(JobKey.jobKey("retryWorkerJob", "DEFAULT"));
        when(retryService.enqueueMessage(MESSAGE_ID_1)).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService, never()).enqueueMessage(MESSAGE_ID_2);
        verify(retryService, never()).enqueueMessage(MESSAGE_ID_3);
        verify(retryJobContext).removeCache("default");
    }

    @Test
    @Timeout(10)
    public void quartzDrainsBatchWhenItHoldsTheOnlyExecutorThread(@Mock Domain domain) throws Exception {
        ThreadPoolExecutor sharedPool = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(sharedPool));
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            Future<Integer> quartz = sharedPool.submit(() -> sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3, () -> false));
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
    public void queuedHelperExitsAfterSchedulingFailureWithoutReprocessingIds() {
        AtomicReference<Runnable> queued = new AtomicReference<>();
        doAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            if (!queued.compareAndSet(null, task)) {
                throw new SchedulingException("second submission failed");
            }
            return null;
        }).when(taskExecutor).execute(any(Runnable.class));
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        assertEquals(3, sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3, () -> false));
        queued.get().run();

        verify(taskExecutor, times(2)).execute(any(Runnable.class));
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verifyNoMoreInteractions(retryService);
    }

    @Test
    @Timeout(15)
    public void timeoutReturnsBeforeCancelledHelpersFinishTheirTransactions(@Mock Domain domain) throws Exception {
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
                return sendRetryWorker.enqueueInParallel(messageIds, null, 3, () -> false);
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
    public void interruptedCallerCancelsUnfinishedHelpersAndRestoresInterrupt() throws Exception {
        CountDownLatch helpersEnqueuing = new CountDownLatch(2);
        CountDownLatch callerAwaitingHelpers = new CountDownLatch(1);
        CountDownLatch helpersInterrupted = new CountDownLatch(2);
        CountDownLatch releaseHelpers = new CountDownLatch(1);
        AtomicReference<Thread> quartz = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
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
                int enqueued = sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3, () -> false);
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
    public void enqueueInParallelStopsWhenShouldStopBecomesTrue(@Mock Domain domain) throws Exception {
        List<Long> messageIds = Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L);
        AtomicInteger checks = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS)).thenReturn(10);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            int enqueued = sendRetryWorker.enqueueInParallel(messageIds, null, 2, () -> checks.incrementAndGet() > 1);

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
        RetryJobContext.RetryLegCache cache = new RetryJobContext.RetryLegCache();

        when(domain.getCode()).thenReturn("default");
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(3);
        when(retryJobContext.createCache("default")).thenReturn(cache);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(anyLong())).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);

        verify(retryService).getMessagesNotAlreadyScheduled();
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);
        verify(retryJobContext).removeCache("default");
        verifyNoMoreInteractions(retryService);
        verifyNoInteractions(simpleThreadPoolTaskExecutor);
    }

    @Test
    public void executeJobLogsWarningWhenConfiguredThreadsExceedsThreshold(@Mock JobExecutionContext context,
                                                                           @Mock Domain domain) throws Exception {
        RetryJobContext.RetryLegCache cache = new RetryJobContext.RetryLegCache();
        Logger logger = (Logger) LoggerFactory.getLogger(SendRetryWorker.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        try {
            when(domain.getCode()).thenReturn("default");
            when(configurationDAO.configurationExists()).thenReturn(true);
            when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(100);
            when(retryJobContext.createCache("default")).thenReturn(cache);
            when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
            when(retryService.enqueueMessage(anyLong())).thenReturn(true);

            sendRetryWorker.executeJob(context, domain);

            verify(taskExecutor, times(2)).execute(any(Runnable.class));
            verify(retryJobContext, times(1)).removeCache("default");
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

    @Test
    @Timeout(10)
    public void parallelEnqueueSharesSameCacheHolderAcrossCoordinatorAndHelpersAndClearsThreadLocals(@Mock Domain domain) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch bothThreadsObserved = new CountDownLatch(2);
        Set<Thread> participatingThreads = ConcurrentHashMap.newKeySet();
        Set<RetryJobContext.RetryLegCache> observedHolders = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
            when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS)).thenReturn(30);
            when(retryService.enqueueMessage(anyLong())).thenAnswer(invocation -> {
                RetryJobContext.RetryLegCache holder = RetryJobContext.get();
                assertNotNull(holder, "Shared LegConfiguration cache holder must be bound on worker thread");
                observedHolders.add(holder);
                if (participatingThreads.add(Thread.currentThread())) {
                    bothThreadsObserved.countDown();
                }
                assertTrue(bothThreadsObserved.await(5, TimeUnit.SECONDS));
                return true;
            });

            assertEquals(3, sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, new RetryJobContext.RetryLegCache(), 2, () -> false));
            assertNull(RetryJobContext.get(), "Coordinator ThreadLocal must be cleared after batch");
            assertEquals(2, participatingThreads.size(), "Both coordinator and helper should participate");
            assertEquals(1, observedHolders.size(), "Coordinator and helper must share the exact same holder");
            assertNull(pool.submit(RetryJobContext::get).get(5, TimeUnit.SECONDS), "Helper ThreadLocal must be cleared after batch");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void executeJobUsesNewHolderForEachExecutionAndUnregistersIt(@Mock JobExecutionContext context) throws Exception {
        Domain domain = new Domain("default", "default");
        RetryJobContext cacheContext = new RetryJobContext(domainContextProvider, domibusPropertyProvider);
        ReflectionTestUtils.setField(sendRetryWorker, "retryJobContext", cacheContext);
        List<RetryJobContext.RetryLegCache> observedHolders = new ArrayList<>();
        List<Map<?, ?>> observedMaps = new ArrayList<>();

        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(Collections.singletonList(MESSAGE_ID_1));
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED)).thenReturn(true);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(MESSAGE_ID_1)).thenAnswer(invocation -> {
            RetryJobContext.RetryLegCache holder = RetryJobContext.get();
            assertNotNull(holder);
            assertNotNull(holder.cache);
            observedHolders.add(holder);
            observedMaps.add(holder.cache);
            return true;
        });

        sendRetryWorker.executeJob(context, domain);
        sendRetryWorker.executeJob(context, domain);

        assertEquals(2, observedHolders.size());
        assertNotSame(observedHolders.get(0), observedHolders.get(1));
        assertNull(RetryJobContext.get());
        cacheContext.propertyValueChanged(domain.getCode(), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED, "true");
        for (int i = 0; i < observedHolders.size(); i++) {
            assertSame(observedMaps.get(i), observedHolders.get(i).cache, "Finished executions must not receive notifications");
        }
    }

    @Test
    public void executeJobUnregistersHolderWhenEnqueueFails(@Mock JobExecutionContext context) throws Exception {
        Domain domain = new Domain("default", "default");
        RetryJobContext cacheContext = new RetryJobContext(domainContextProvider, domibusPropertyProvider);
        ReflectionTestUtils.setField(sendRetryWorker, "retryJobContext", cacheContext);
        AtomicReference<RetryJobContext.RetryLegCache> observedHolder = new AtomicReference<>();

        when(configurationDAO.configurationExists()).thenReturn(true);
        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS)).thenReturn(1);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED)).thenReturn(true);
        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);
        when(retryService.enqueueMessage(MESSAGE_ID_1)).thenAnswer(invocation -> {
            observedHolder.set(RetryJobContext.get());
            throw new IllegalStateException("Enqueue failed");
        });

        sendRetryWorker.executeJob(context, domain);

        assertNotNull(observedHolder.get());
        assertNull(RetryJobContext.get());
        Map<?, ?> originalMap = observedHolder.get().cache;
        cacheContext.propertyValueChanged(domain.getCode(), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED, "true");
        assertSame(originalMap, observedHolder.get().cache, "Failed execution must not receive notifications");
    }
}
