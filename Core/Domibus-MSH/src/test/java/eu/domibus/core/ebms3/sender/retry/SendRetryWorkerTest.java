package eu.domibus.core.ebms3.sender.retry;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.pmode.ConfigurationDAO;
import mockit.*;
import mockit.integration.junit4.JMockit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.quartz.JobExecutionContext;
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
import static org.junit.Assert.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@RunWith(JMockit.class)
public class SendRetryWorkerTest {

    public static final long MESSAGE_ID_1 = 123;
    public static final long MESSAGE_ID_2 = 456;
    public static final long MESSAGE_ID_3 = 789;

    private static List<Long> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @Tested
    SendRetryWorker sendRetryWorker;

    @Injectable
    RetryService retryService;

    @Injectable
    DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    SchedulingTaskExecutor taskExecutor;

    @Injectable
    AuthUtils authUtils;

    @Injectable
    DomainService domainService;

    @Injectable
    DomainContextProvider domainContextProvider;

    @Injectable
    DatabaseUtil databaseUtil;

    @Injectable
    ConfigurationDAO configurationDAO;


    @Test
    public void executeJob(@Injectable JobExecutionContext context, @Injectable Domain domain) throws Exception {

        new Expectations(sendRetryWorker) {{
            retryService.getMessagesNotAlreadyScheduled();
            result = QUEUED_MESSAGEIDS;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS);
            result = 1;

            domibusPropertyProvider.getBooleanProperty(DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
            result = true;

            retryService.enqueueMessage(anyLong);

            configurationDAO.configurationExists();
            result = true;
        }};

        sendRetryWorker.executeJob(context, domain);

        new FullVerifications() {{
            retryService.enqueueMessage(MESSAGE_ID_1);
            retryService.enqueueMessage(MESSAGE_ID_2);
            retryService.enqueueMessage(MESSAGE_ID_3);
        }};
    }

    @Test(timeout = 10000)
    public void quartzDrainsBatchWhenItHoldsTheOnlyExecutorThread(@Injectable Domain domain) throws Exception {
        ThreadPoolExecutor sharedPool = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(sharedPool));
            new Expectations() {{
                retryService.enqueueMessage(anyLong);
                result = true;
                times = QUEUED_MESSAGEIDS.size();
            }};

            Future<Integer> quartz = sharedPool.submit(() -> sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3));
            assertEquals(3, quartz.get(3, TimeUnit.SECONDS).intValue());
            // This runs after both queued helpers get their turn on the pool.
            assertEquals(0, sharedPool.submit(() -> sharedPool.getQueue().size()).get(3, TimeUnit.SECONDS).intValue());

            new FullVerifications(retryService, domainContextProvider, authUtils) {{
                domainContextProvider.getCurrentDomain();
                retryService.enqueueMessage(MESSAGE_ID_1);
                retryService.enqueueMessage(MESSAGE_ID_2);
                retryService.enqueueMessage(MESSAGE_ID_3);
            }};
        } finally {
            // Let a queued helper finish even if a regression leaves Quartz stuck in get().
            sharedPool.setMaximumPoolSize(2);
            sharedPool.setCorePoolSize(2);
            sharedPool.shutdown();
        }
    }

    @Test(timeout = 5000)
    public void queuedHelperExitsAfterSchedulingFailureWithoutReprocessingIds(@Injectable Domain domain) {
        AtomicReference<Runnable> queued = new AtomicReference<>();
        new Expectations() {{
            taskExecutor.execute((Runnable) any);
            result = new Delegate<Void>() {
                public void execute(Runnable task) {
                    if (!queued.compareAndSet(null, task)) {
                        throw new SchedulingException("second submission failed");
                    }
                }
            };
            times = 2;
            retryService.enqueueMessage(anyLong);
            result = true;
            times = 3;
        }};

        assertEquals(3, sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3));
        queued.get().run();

        new FullVerifications(retryService) {{
            retryService.enqueueMessage(MESSAGE_ID_1);
            retryService.enqueueMessage(MESSAGE_ID_2);
            retryService.enqueueMessage(MESSAGE_ID_3);
        }};
    }

    @Test(timeout = 15000)
    public void timeoutReturnsBeforeCancelledHelpersFinishTheirTransactions(@Injectable Domain domain) throws Exception {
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
            new Expectations() {{
                domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
                result = 1;
                times = 1;
                domainContextProvider.getCurrentDomain();
                result = domain;
                retryService.enqueueMessage(anyLong);
                result = new Delegate<Boolean>() {
                    public boolean enqueue(long id) throws InterruptedException {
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
                    }
                };
            }};

            Future<Integer> caller = pool.submit(() -> {
                quartz.set(Thread.currentThread());
                return sendRetryWorker.enqueueInParallel(messageIds, null, 3);
            });
            assertTrue(helpersInTransaction.await(5, TimeUnit.SECONDS));
            assertTrue("Both helpers should receive the cancellation request", helpersInterrupted.await(5, TimeUnit.SECONDS));
            assertEquals("Only Quartz's two successes have a confirmed count", 2, caller.get(5, TimeUnit.SECONDS).intValue());
            assertEquals("Both helpers still have an enqueue in progress", 2, helperSuccesses.get());

            finishTransactions.countDown();
            pool.shutdown();
            assertTrue("Helpers should finish and clear their context", pool.awaitTermination(5, TimeUnit.SECONDS));
            assertEquals("Both cancelled helpers committed work before exiting", 3, helperSuccesses.get());
            assertEquals(new HashSet<>(messageIds), attempted);
            assertEquals("The shared timeout should produce one cancellation warning", 1L, appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("Retry helpers still running after [1] seconds"))
                    .count());
            assertEquals(1L, appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("counts from [2] cancelled helpers are unavailable"))
                    .count());

            new FullVerifications(domainContextProvider, authUtils) {{
                domainContextProvider.setCurrentDomain(domain);
                times = 2;
                authUtils.setAuthenticationToSecurityContext("retry_user", "retry_password");
                times = 2;
                domainContextProvider.clearCurrentDomain();
                times = 2;
                authUtils.clearSecurityContext();
                times = 2;
            }};
        } finally {
            finishTransactions.countDown();
            pool.shutdownNow();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test(timeout = 15000)
    public void interruptedCallerCancelsUnfinishedHelpersAndRestoresInterrupt() throws Exception {
        CountDownLatch helpersEnqueuing = new CountDownLatch(2);
        CountDownLatch callerAwaitingHelpers = new CountDownLatch(1);
        CountDownLatch helpersInterrupted = new CountDownLatch(2);
        CountDownLatch releaseHelpers = new CountDownLatch(1);
        AtomicReference<Thread> quartz = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            new Expectations() {{
                domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
                result = new Delegate<Integer>() {
                    public Integer timeout(String property) {
                        callerAwaitingHelpers.countDown();
                        return 60;
                    }
                };
                retryService.enqueueMessage(anyLong);
                result = new Delegate<Boolean>() {
                    public boolean enqueue(long id) throws InterruptedException {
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
                    }
                };
                times = QUEUED_MESSAGEIDS.size();
            }};

            Future<Boolean> caller = pool.submit(() -> {
                quartz.set(Thread.currentThread());
                int enqueued = sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, null, 3);
                assertEquals("Only the coordinator has completed an enqueue", 1, enqueued);
                return Thread.currentThread().isInterrupted();
            });

            assertTrue(callerAwaitingHelpers.await(5, TimeUnit.SECONDS));
            quartz.get().interrupt();
            assertTrue("Both helpers should receive cancellation", helpersInterrupted.await(5, TimeUnit.SECONDS));
            assertTrue("Quartz should return with its interrupt restored while both helpers are blocked",
                    caller.get(5, TimeUnit.SECONDS));
        } finally {
            releaseHelpers.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void executeJobFallsBackToSequentialWhenExecutorIsSimpleThreadPool(@Injectable JobExecutionContext context,
                                                                              @Injectable Domain domain,
                                                                              @Injectable SimpleThreadPoolTaskExecutor simpleThreadPoolTaskExecutor) throws Exception {
        ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", simpleThreadPoolTaskExecutor);

        new Expectations() {{
            configurationDAO.configurationExists();
            result = true;

            retryService.getMessagesNotAlreadyScheduled();
            result = QUEUED_MESSAGEIDS;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS);
            result = 3;

            domibusPropertyProvider.getBooleanProperty(DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
            result = true;

            retryService.enqueueMessage(anyLong);
            result = true;
        }};

        sendRetryWorker.executeJob(context, domain);

        new FullVerifications() {{
            retryService.enqueueMessage(MESSAGE_ID_1);
            retryService.enqueueMessage(MESSAGE_ID_2);
            retryService.enqueueMessage(MESSAGE_ID_3);
        }};
    }

    @Test
    public void executeJobLogsWarningWhenConfiguredThreadsExceedsThreshold(@Injectable JobExecutionContext context,
                                                                           @Injectable Domain domain) throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(SendRetryWorker.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        try {
            new Expectations() {{
                configurationDAO.configurationExists();
                result = true;

                retryService.getMessagesNotAlreadyScheduled();
                result = QUEUED_MESSAGEIDS;

                domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_THREADS);
                result = SendRetryWorker.WARN_RETRY_THREADS_THRESHOLD + 1;

                taskExecutor.execute((Runnable) any);
                times = 2;

                retryService.enqueueMessage(anyLong);
                result = true;
            }};

            sendRetryWorker.executeJob(context, domain);

            assertTrue(listAppender.list.stream().anyMatch(event ->
                    event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains(DOMIBUS_MSH_RETRY_THREADS)));
        } finally {
            logger.detachAppender(listAppender);
        }
    }

    @Test
    public void setQuartzJobSecurityContext() {

        sendRetryWorker.setQuartzJobSecurityContext();

        new FullVerifications() {{
            authUtils.setAuthenticationToSecurityContext("retry_user", "retry_password");
        }};
    }

    @Test(timeout = 10000)
    public void parallelEnqueueSharesSameLegCacheAcrossCoordinatorAndHelpersAndClearsThreadLocals(@Injectable Domain domain) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch bothThreadsObserved = new CountDownLatch(2);
        Set<Thread> participatingThreads = ConcurrentHashMap.newKeySet();
        Set<RetryJobContext.RetryLegCache> observedMaps = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        try {
            ReflectionTestUtils.setField(sendRetryWorker, "taskExecutor", new ConcurrentTaskExecutor(pool));
            new Expectations() {{
                domainContextProvider.getCurrentDomain();
                result = domain;
                domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
                result = 30;
                retryService.enqueueMessage(anyLong);
                result = new Delegate<Boolean>() {
                    public boolean enqueue(long id) throws InterruptedException {
                        RetryJobContext.RetryLegCache map = RetryJobContext.get();
                        assertNotNull("Shared LegConfiguration cache must be bound on worker thread", map);
                        observedMaps.add(map);
                        if (participatingThreads.add(Thread.currentThread())) {
                            bothThreadsObserved.countDown();
                        }
                        assertTrue(bothThreadsObserved.await(5, TimeUnit.SECONDS));
                        return true;
                    }
                };
            }};

            assertEquals(3, sendRetryWorker.enqueueInParallel(QUEUED_MESSAGEIDS, RetryJobContext.newSharedCache(), 2));
            assertNull("Coordinator ThreadLocal must be cleared after batch", RetryJobContext.get());
            assertEquals("Both coordinator and helper should participate", 2, participatingThreads.size());
            assertEquals("Coordinator and helper must share the exact same Map instance", 1, observedMaps.size());
            assertNull("Helper ThreadLocal must be cleared after batch", pool.submit(RetryJobContext::get).get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

}
