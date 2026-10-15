package eu.domibus.core.ratelimit;

import com.hazelcast.config.Config;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.EntryProcessor;
import com.hazelcast.map.IMap;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.DomibusRateLimitAcquisitionTimeoutException;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.ratelimit.hazelcast.HazelcastRateLimiterStorage;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests the public service using real limiter code, while controlling when the mocked Hazelcast API delivers results.
 */
@Timeout(30)
class RateLimiterCoordinationIT extends AbstractTomcatTestIT {
    private final RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
    private final RateLimitConfiguration configuration = configuration(20);

    private RateLimitConfiguration configuration(long limit) {
        return RateLimitConfiguration.builder()
                .ruleId("coordination").limit(limit).windowMillis(60_000).bucketMillis(5_000)
                .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
                .maxLeaseUnits(10).maxLeasePercentage(100).leaseTtlMillis(5_000).build();
    }

    @Test
    void concurrentRequestsCanUseTheEntireReservedAllowance() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service();
        Attempt first = new Attempt(() -> service.tryConsume(key, configuration));
        Attempt second = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            first.awaitWaiting();
            second.awaitWaiting();
            replies.release();
            assertTrue(first.result.get(5, TimeUnit.SECONDS).isAccepted());
            assertTrue(second.result.get(5, TimeUnit.SECONDS).isAccepted());
            for (int remaining = 0; remaining < 18; remaining++) {
                assertTrue(service.tryConsume(key, configuration).isAccepted(), "Every reserved token remains usable");
            }
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, configuration).getOutcome());
        } finally {
            replies.release();
            first.close();
            second.close();
        }
    }

    @Test
    void aRaisedLimitDoesNotReuseADenialFromAnOlderPendingAcquisition() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service();
        replies.release();
        assertTrue(service.tryConsume(key, configuration, 20).isAccepted());
        replies.delay();
        Attempt first = new Attempt(() -> service.tryConsume(key, configuration));
        first.awaitWaiting();
        Attempt raised = new Attempt(() -> service.tryConsume(key, configuration(30)));
        try {
            raised.awaitWaiting();
            replies.release();
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, first.result.get(5, TimeUnit.SECONDS).getOutcome());
            assertTrue(raised.result.get(5, TimeUnit.SECONDS).isAccepted());
        } finally {
            replies.release();
            first.close();
            raised.close();
        }
    }

    @Test
    void timedOutCallersLeaveOnePendingAcquisitionAndDoNotSpendItsLateGrant() {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service(40);
        assertThrows(DomibusRateLimitAcquisitionTimeoutException.class, () -> service.tryConsume(key, configuration));
        assertThrows(DomibusRateLimitAcquisitionTimeoutException.class, () -> service.tryConsume(key, configuration));

        replies.release();
        for (int remaining = 0; remaining < 20; remaining++) {
            assertTrue(service.tryConsume(key, configuration).isAccepted(), "Timeouts must not consume the late grant");
        }
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, configuration).getOutcome());
    }

    @Test
    void aLateGrantKeepsItsOriginalExpiry() {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service(40);
        assertThrows(DomibusRateLimitAcquisitionTimeoutException.class, () -> service.tryConsume(key, configuration));
        replies.clock.millis += 4_999;
        replies.release();
        assertEquals(0L, service.tryConsume(key, configuration).getGrantedUnits());

        replies.clock.millis++;
        assertEquals(10L, service.tryConsume(key, configuration).getGrantedUnits(),
                "The late lease expired at the original deadline, so another batch is needed");
        assertTrue(service.tryConsume(key, configuration, 9).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, configuration).getOutcome());
    }

    @Test
    void aGrantExpiringWhileTheCallerWaitsCannotAdmitThatCaller() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service();
        Attempt attempt = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            attempt.awaitWaiting();
            replies.clock.millis += 5_000;
            replies.release();
            assertTrue(attempt.result.get(5, TimeUnit.SECONDS).isAccepted());
            // Only the second ten-token reservation can be used; the expired first batch stays charged.
            assertTrue(service.tryConsume(key, configuration, 9).isAccepted());
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, configuration).getOutcome());
        } finally {
            replies.release();
            attempt.close();
        }
    }

    @Test
    void interruptingOneWaiterDoesNotCancelTheSharedGrantOrChargeThatWaiter() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service();
        Attempt cancelled = new Attempt(() -> service.tryConsume(key, configuration));
        Attempt survivor = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            cancelled.awaitWaiting();
            survivor.awaitWaiting();
            cancelled.thread.interrupt();
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> cancelled.result.get(5, TimeUnit.SECONDS));
            assertInstanceOf(DomibusRateLimitCancellationException.class, failure.getCause());
            assertTrue(cancelled.interruptedOnFailure);
            replies.release();
            assertTrue(survivor.result.get(5, TimeUnit.SECONDS).isAccepted());
            for (int remaining = 0; remaining < 19; remaining++) {
                assertTrue(service.tryConsume(key, configuration).isAccepted());
            }
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, configuration).getOutcome());
        } finally {
            replies.release();
            cancelled.close();
            survivor.close();
        }
    }

    @Test
    void anUnrelatedKeyCanAcquireWhileAnotherKeyIsWaiting() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        replies.delayedKey = key.toStorageKey(configuration);
        RateLimiterService service = replies.service();
        Attempt waiting = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            waiting.awaitWaiting();
            RateLimitKey other = RateLimitKey.global("other-domain", RateLimitDirection.RECEIVING);
            assertTrue(service.tryConsume(other, configuration).isAccepted());
            replies.release();
            assertTrue(waiting.result.get(5, TimeUnit.SECONDS).isAccepted());
        } finally {
            replies.release();
            waiting.close();
        }
    }

    private static class ControlledReplies {
        final MutableClock clock = new MutableClock();
        final Map<String, RateLimiterClusterState> states = new HashMap<>();
        final List<Runnable> replies = new ArrayList<>();
        final IMap<String, RateLimiterClusterState> map;
        final HazelcastInstance member;
        boolean released;
        String delayedKey;

        @SuppressWarnings("unchecked")
        ControlledReplies() {
            map = mock(IMap.class);
            when(map.submitToKey(anyString(), any())).thenAnswer(invocation ->
                    submit(invocation.getArgument(0), invocation.getArgument(1)));
            member = mock(HazelcastInstance.class);
            when(member.getConfig()).thenReturn(new Config());
            when(member.<String, RateLimiterClusterState>getMap(anyString())).thenReturn(map);
        }

        synchronized CompletableFuture<RateLimitLeaseResult> submit(String key,
                EntryProcessor<String, RateLimiterClusterState, RateLimitLeaseResult> processor) {
            Map.Entry<String, RateLimiterClusterState> entry = new AbstractMap.SimpleEntry<>(key, states.get(key));
            RateLimitLeaseResult result = processor.process(entry);
            states.put(key, entry.getValue());
            CompletableFuture<RateLimitLeaseResult> future = new CompletableFuture<>();
            if (released || (delayedKey != null && !delayedKey.equals(key))) {
                future.complete(result);
            } else {
                replies.add(() -> future.complete(result));
            }
            return future;
        }

        void release() {
            List<Runnable> delivery;
            synchronized (this) {
                released = true;
                delivery = new ArrayList<>(replies);
                replies.clear();
            }
            delivery.forEach(Runnable::run);
        }

        synchronized void delay() {
            released = false;
        }

        RateLimiterService service() {
            return service(5_000L);
        }

        RateLimiterService service(long timeoutMillis) {
            return new DefaultRateLimiterService(new HazelcastRateLimiterStorage(member,
                    RateLimiterHazelcastMapConfiguration.builder().mapName("coordination")
                            .backupCount(1).timeToLiveSeconds(0).maxIdleSeconds(0).build()), clock, timeoutMillis);
        }
    }

    private static class Attempt implements AutoCloseable {
        final CompletableFuture<RateLimitDecision> result = new CompletableFuture<>();
        final Thread thread;
        volatile boolean interruptedOnFailure;

        Attempt(java.util.function.Supplier<RateLimitDecision> action) {
            thread = new Thread(() -> {
                try {
                    result.complete(action.get());
                } catch (Throwable failure) {
                    interruptedOnFailure = Thread.currentThread().isInterrupted();
                    result.completeExceptionally(failure);
                }
            });
            thread.start();
        }

        void awaitWaiting() throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (thread.getState() != Thread.State.WAITING && thread.getState() != Thread.State.TIMED_WAITING) {
                assertTrue(thread.isAlive() && System.nanoTime() < deadline, "Caller must reach its pending reply");
                Thread.sleep(1);
            }
        }

        @Override
        public void close() throws InterruptedException {
            thread.interrupt();
            thread.join(5_000);
            assertTrue(!thread.isAlive(), "Caller must finish");
        }
    }

    private static class MutableClock extends Clock {
        volatile long millis = 100_000;
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return Instant.ofEpochMilli(millis); }
    }
}
