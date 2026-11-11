package eu.domibus.core.ratelimit;

import com.hazelcast.config.Config;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.EntryProcessor;
import com.hazelcast.map.IMap;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.DomibusRateLimitAcquisitionTimeoutException;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.RateLimitAcquisitionBudget;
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

    private final RateLimitConfiguration partialRefillConfiguration = configuration(12);

    private RateLimitConfiguration configuration(long limit) {
        return RateLimitConfiguration.builder()
                .ruleId("coordination").limit(limit).windowMillis(60_000).bucketMillis(5_000)
                .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
                .leaseBatchUnits(10).maxLeasePercentage(100).build();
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

    /**
     * Storage has two units left under the same rule limit. A caller needing two joins an outstanding
     * six-unit refill and must be able to acquire its two units after the larger refill is denied.
     */
    @Test
    void smallerRequestCanRefillAfterJoiningADeniedLargerRequest() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = replies.service();
        replies.release();
        assertTrue(service.tryConsume(key, partialRefillConfiguration, 10).isAccepted());
        replies.delay();

        try (Attempt larger = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 6))) {
            larger.awaitWaiting();
            try (Attempt smaller = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 2))) {
                smaller.awaitWaiting();
                replies.release();
                RateLimitDecision denied = larger.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
                RateLimitDecision admitted = smaller.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.ACCEPTED, admitted.getOutcome());
                assertEquals(2L, admitted.getGrantedUnits());
            }
        } finally {
            replies.release();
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

    /**
     * Storage has reserved the missing two units before delivering the reply. A competing caller
     * cannot spend the four units held by the original attempt. A caller still waiting at publication
     * cannot take the two units needed to complete that attempt either.
     */
    @Test
    void competingRequestCannotSpendLocalUnitsHeldForPartialRefill() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = serviceWithFourLocalUnitsAndDelayedRefills(replies);
        try (Attempt owner = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 6))) {
            owner.awaitWaiting();
            RateLimitAcquisitionBudget competingBudget = new RateLimitAcquisitionBudget(100);
            assertThrows(DomibusRateLimitAcquisitionTimeoutException.class,
                    () -> service.tryConsume(key, partialRefillConfiguration, 4, competingBudget));

            try (Attempt joiner = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 2))) {
                joiner.awaitWaiting();
                replies.release();
                RateLimitDecision admitted = owner.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.ACCEPTED, admitted.getOutcome());
                assertEquals(2L, admitted.getGrantedUnits());
                RateLimitDecision denied = joiner.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
            }
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, partialRefillConfiguration).getOutcome());
        } finally {
            replies.release();
        }
    }

    /**
     * Interrupts the owner after storage reserves the two missing units but before it delivers the grant.
     * Another caller can spend the original four immediately and the delayed two exactly once.
     */
    @Test
    void interruptingPartialRefillOwnerRestoresItsHoldBeforeTheLateGrant() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = serviceWithFourLocalUnitsAndDelayedRefills(replies);
        try (Attempt owner = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 6))) {
            owner.awaitWaiting();
            owner.thread.interrupt();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> owner.result.get(5, TimeUnit.SECONDS));
            assertInstanceOf(DomibusRateLimitCancellationException.class, failure.getCause());
            assertTrue(owner.interruptedOnFailure);

            RateLimitDecision restored = service.tryConsume(key, partialRefillConfiguration, 4);
            assertEquals(RateLimitOutcome.ACCEPTED, restored.getOutcome());
            assertEquals(0L, restored.getGrantedUnits());
        } finally {
            replies.release();
        }

        RateLimitDecision lateGrant = service.tryConsume(key, partialRefillConfiguration, 2);
        assertEquals(RateLimitOutcome.ACCEPTED, lateGrant.getOutcome());
        assertEquals(0L, lateGrant.getGrantedUnits());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, partialRefillConfiguration).getOutcome());
    }

    /**
     * The original four units expire exactly when the two-unit refill arrives. They cannot
     * complete the six-unit request, and its rejected attempt leaves the two new units usable.
     */
    @Test
    void expiredContributionCannotCompletePartialRefill() throws Exception {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = serviceWithFourLocalUnitsAndDelayedRefills(replies);
        replies.clock.millis += 4_000;
        try (Attempt owner = new Attempt(() -> service.tryConsume(key, partialRefillConfiguration, 6))) {
            owner.awaitWaiting();
            replies.clock.millis += 1_000;
            replies.release();

            RateLimitDecision rejected = owner.result.get(5, TimeUnit.SECONDS);
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, rejected.getOutcome());
            RateLimitDecision remaining = service.tryConsume(key, partialRefillConfiguration, 2);
            assertEquals(RateLimitOutcome.ACCEPTED, remaining.getOutcome());
            assertEquals(0L, remaining.getGrantedUnits(), "The two units from the refill were already reserved");
        } finally {
            replies.release();
        }
    }

    /**
     * A timeout releases the four held units before the delayed grant arrives. Subsequent requests
     * spend the older units first, leaving exactly the two newer units at the original lease's expiry.
     */
    @Test
    void timedOutPartialRefillReleasesItsContributionAndKeepsEachExpiry() {
        ControlledReplies replies = new ControlledReplies();
        RateLimiterService service = serviceWithFourLocalUnitsAndDelayedRefills(replies);
        replies.clock.millis += 1_000;
        RateLimitAcquisitionBudget budget = new RateLimitAcquisitionBudget(100);
        try {
            assertThrows(DomibusRateLimitAcquisitionTimeoutException.class,
                    () -> service.tryConsume(key, partialRefillConfiguration, 6, budget));
            // The original grant is available as soon as its owner stops waiting.
            RateLimitDecision beforeReply = service.tryConsume(key, partialRefillConfiguration);
            assertEquals(RateLimitOutcome.ACCEPTED, beforeReply.getOutcome());
            assertEquals(3L, beforeReply.getRemainingLocalUnits());
        } finally {
            replies.release();
        }

        RateLimitDecision afterReply = service.tryConsume(key, partialRefillConfiguration, 2);
        assertEquals(RateLimitOutcome.ACCEPTED, afterReply.getOutcome());
        assertEquals(3L, afterReply.getRemainingLocalUnits());
        replies.clock.millis += 4_000;
        RateLimitDecision beforeNewExpiry = service.tryConsume(key, partialRefillConfiguration, 2);
        assertEquals(RateLimitOutcome.ACCEPTED, beforeNewExpiry.getOutcome());
        assertEquals(0L, beforeNewExpiry.getRemainingLocalUnits());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service.tryConsume(key, partialRefillConfiguration).getOutcome());
    }

    /**
     * Consuming six of the initial ten leaves four local units and two unreserved units in storage.
     * The clock stays fixed until the test advances it. Only subsequent storage replies are delayed.
     */
    private RateLimiterService serviceWithFourLocalUnitsAndDelayedRefills(ControlledReplies replies) {
        replies.release();
        RateLimiterService service = replies.service();
        RateLimitDecision initial = service.tryConsume(key, partialRefillConfiguration, 6);
        assertEquals(RateLimitOutcome.ACCEPTED, initial.getOutcome());
        assertEquals(4L, initial.getRemainingLocalUnits());
        replies.delay();
        return service;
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
