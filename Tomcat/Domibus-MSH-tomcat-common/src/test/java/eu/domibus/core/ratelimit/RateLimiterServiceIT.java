package eu.domibus.core.ratelimit;

import com.hazelcast.cluster.MembershipEvent;
import com.hazelcast.cluster.MembershipListener;
import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.ratelimit.hazelcast.HazelcastRateLimiterStorage;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static eu.domibus.core.ratelimit.AbstractRateLimiterIT.memberConfiguration;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Public core contract against real local storage and real two-member Hazelcast storage.
 * Time is controlled, and a delegating counter observes storage acquisitions without stubbing them.
 */
@Timeout(60)
class RateLimiterServiceIT extends AbstractTomcatTestIT {

    private static HazelcastInstance firstMember;
    private static HazelcastInstance secondMember;

    @BeforeAll
    @Timeout(120)
    static void startCluster() throws InterruptedException {
        String clusterName = "rate-limiter-it-" + UUID.randomUUID();
        firstMember = Hazelcast.newHazelcastInstance(memberConfiguration(clusterName));
        CountDownLatch joined = new CountDownLatch(1);
        firstMember.getCluster().addMembershipListener(new MembershipListener() {
            @Override
            public void memberAdded(MembershipEvent membershipEvent) {
                joined.countDown();
            }

            @Override
            public void memberRemoved(MembershipEvent membershipEvent) {
            }
        });

        Config secondConfiguration = memberConfiguration(clusterName);
        secondConfiguration.getNetworkConfig().getJoin().getTcpIpConfig()
                .addMember("127.0.0.1:" + firstMember.getCluster().getLocalMember().getAddress().getPort());
        secondMember = Hazelcast.newHazelcastInstance(secondConfiguration);
        assertTrue(joined.await(30, TimeUnit.SECONDS), "Both Hazelcast members must join the test cluster");
        assertEquals(2, firstMember.getCluster().getMembers().size());
        assertEquals(2, secondMember.getCluster().getMembers().size());
    }

    @AfterAll
    static void stopCluster() {
        try {
            if (secondMember != null) {
                secondMember.shutdown();
            }
        } finally {
            if (firstMember != null) {
                firstMember.shutdown();
            }
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void invalidCostsAreRejectedBeforeAcquiringQuota(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        for (long invalidCost : new long[]{0, -1, Long.MIN_VALUE}) {
            DomibusRateLimitException exception = assertThrows(DomibusRateLimitException.class,
                    () -> limiter.service.tryConsume(key, configuration, invalidCost));
            assertTrue(exception.getMessage().contains("requestCost must be greater than zero"));
        }
        assertEquals(0, limiter.storage.acquireCount);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void acceptedDecisionHasNoRetryDelayAndLocalConsumptionDoesNotAcquireAgain(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision acquired = limiter.service.tryConsume(key, configuration);
        RateLimitDecision local = limiter.service.tryConsume(key, configuration);

        assertEquals(RateLimitOutcome.ACCEPTED, acquired.getOutcome());
        assertEquals(RateLimitOutcome.ACCEPTED, local.getOutcome());
        assertTrue(acquired.isAccepted());
        assertTrue(local.isAccepted());
        assertNull(acquired.getRetryAfterMillis());
        assertNull(local.getRetryAfterMillis());
        assertEquals("test", local.getRuleId());
        assertEquals(key.toStorageKey(configuration), local.getStorageKey());
        assertEquals(2L, acquired.getGrantedUnits());
        assertEquals(1L, acquired.getRemainingLocalUnits());
        assertEquals(0L, local.getGrantedUnits());
        assertEquals(0L, local.getRemainingLocalUnits());
        assertEquals(1, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void concurrentCallersUseTheFullAllowanceWithoutOverAdmission(RateLimiterStorageType storageType) throws Exception {
        RateLimitConfiguration configuration = configuration(24, 60_000, 5_000, 6);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        List<List<TestLimiter>> scenarios = List.of(List.of(newLimiter(storageType)), sharedLimiters(storageType));
        for (List<TestLimiter> limiters : scenarios) {
            // Each node has enough callers to consume the whole allowance, regardless of which
            // node wins a batch. Both local contention and shared-store contention are exercised.
            int callerCount = 32 * limiters.size();
            CountDownLatch ready = new CountDownLatch(callerCount);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(callerCount);
            List<Future<RateLimitDecision>> decisions = new ArrayList<>();
            try {
                for (int caller = 0; caller < callerCount; caller++) {
                    RateLimiterService service = limiters.get(caller % limiters.size()).service;
                    decisions.add(executor.submit(() -> {
                        ready.countDown();
                        assertTrue(start.await(10, TimeUnit.SECONDS), "Concurrent callers must be released");
                        return service.tryConsume(key, configuration);
                    }));
                }
                assertTrue(ready.await(10, TimeUnit.SECONDS), "Every caller must reach the start barrier");
                start.countDown();

                int accepted = 0;
                for (Future<RateLimitDecision> decision : decisions) {
                    RateLimitOutcome outcome = decision.get(10, TimeUnit.SECONDS).getOutcome();
                    if (outcome == RateLimitOutcome.ACCEPTED) {
                        accepted++;
                    } else {
                        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, outcome);
                    }
                }
                assertEquals(24, accepted, "Every reserved unit must remain usable without exceeding the shared allowance");
                for (TestLimiter limiter : limiters) {
                    assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED,
                            limiter.service.tryConsume(key, configuration).getOutcome());
                }
            } finally {
                start.countDown();
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS), "Concurrent callers must finish");
            }
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void oversizedRequestDoesNotAcquireOrPreventASmallerRequest(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision oversized = limiter.service.tryConsume(key, configuration, 6L);

        assertFalse(oversized.isAccepted());
        assertEquals(RateLimitOutcome.COST_EXCEEDS_LIMIT, oversized.getOutcome());
        assertEquals("test", oversized.getRuleId());
        assertEquals(key.toStorageKey(configuration), oversized.getStorageKey());
        assertEquals(6L, oversized.getRequestCost());
        assertEquals(5L, oversized.getLimit());
        assertEquals(0L, oversized.getGrantedUnits());
        assertNull(oversized.getRetryAfterMillis());
        assertEquals(0, limiter.storage.acquireCount);

        assertTrue(limiter.service.tryConsume(key, configuration, 5L).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void quotaExhaustionHasARetryEstimateAndDoesNotChargeTheRejectedCost(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(limiter.service.tryConsume(key, configuration, 2L).isAccepted());
        RateLimitDecision exhausted = limiter.service.tryConsume(key, configuration, 4L);

        assertFalse(exhausted.isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getOutcome());
        assertTrue(exhausted.getRetryAfterMillis() > 0L);
        assertEquals("test", exhausted.getRuleId());
        assertEquals(key.toStorageKey(configuration), exhausted.getStorageKey());
        assertEquals(0L, exhausted.getGrantedUnits());
        assertNull(exhausted.getRequestCost());
        assertNull(exhausted.getLimit());

        assertTrue(limiter.service.tryConsume(key, configuration, 3L).isAccepted());
        assertEquals(3, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void oversizedRejectionLeavesExistingLocalUnitsAvailable(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 5);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(RateLimitOutcome.COST_EXCEEDS_LIMIT, limiter.service.tryConsume(key, configuration, 6L).getOutcome());

        RateLimitDecision smaller = limiter.service.tryConsume(key, configuration, 4L);
        assertTrue(smaller.isAccepted());
        assertEquals(0L, smaller.getGrantedUnits());
        assertEquals(1, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void decisionsPreserveTheirOutcomeAndOptionalContextWhenSerialized(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(3, 60_000, 10_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitDecision accepted = limiter.service.tryConsume(key, configuration);
        RateLimitDecision exhausted = limiter.service.tryConsume(key, configuration, 3L);
        RateLimitDecision oversized = limiter.service.tryConsume(key, configuration, 4L);

        for (RateLimitDecision decision : List.of(accepted, exhausted, oversized)) {
            RateLimitDecision restored = SerializationUtils.clone(decision);

            assertEquals(decision.getOutcome(), restored.getOutcome());
            assertEquals(decision.isAccepted(), restored.isAccepted());
            assertEquals(decision.getStorageKey(), restored.getStorageKey());
            assertEquals(decision.getRuleId(), restored.getRuleId());
            assertEquals(decision.getGrantedUnits(), restored.getGrantedUnits());
            assertEquals(decision.getRemainingLocalUnits(), restored.getRemainingLocalUnits());
            assertEquals(decision.getRetryAfterMillis(), restored.getRetryAfterMillis());
            assertEquals(decision.getRequestCost(), restored.getRequestCost());
            assertEquals(decision.getLimit(), restored.getLimit());
        }
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void consumesLocalLeaseBeforeAskingStorageAgain(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision firstBatch = limiter.service.tryConsume(key, configuration);
        RateLimitDecision firstLocal = limiter.service.tryConsume(key, configuration);
        RateLimitDecision secondBatch = limiter.service.tryConsume(key, configuration);
        RateLimitDecision secondLocal = limiter.service.tryConsume(key, configuration);
        RateLimitDecision finalPartialBatch = limiter.service.tryConsume(key, configuration);
        RateLimitDecision rejected = limiter.service.tryConsume(key, configuration);

        for (RateLimitDecision accepted : List.of(firstBatch, firstLocal, secondBatch, secondLocal, finalPartialBatch)) {
            assertEquals(RateLimitOutcome.ACCEPTED, accepted.getOutcome());
        }
        assertEquals(2L, firstBatch.getGrantedUnits());
        assertEquals(0L, firstLocal.getGrantedUnits());
        assertEquals(2L, secondBatch.getGrantedUnits());
        assertEquals(0L, secondLocal.getGrantedUnits());
        assertEquals(1L, finalPartialBatch.getGrantedUnits(), "The last grant is limited to the remaining shared allowance");
        assertEquals(0L, finalPartialBatch.getRemainingLocalUnits());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, rejected.getOutcome());
        assertEquals(4, limiter.storage.acquireCount);
    }

    /**
     * Reserving five of seven units and spending one leaves four locally and two in storage.
     * A single six-unit request can consume the entire remainder before either grant expires.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void partialLocalLeaseCombinesWithTheMissingSharedUnits(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(7, 60_000, 5_000, 5);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision first = limiter.service.tryConsume(key, configuration, 1);
        assertEquals(5L, first.getGrantedUnits());
        assertEquals(4L, first.getRemainingLocalUnits());

        RateLimitDecision combined = limiter.service.tryConsume(key, configuration, 6);
        assertEquals(RateLimitOutcome.ACCEPTED, combined.getOutcome());
        assertEquals(2L, combined.getGrantedUnits());
        assertEquals(0L, combined.getRemainingLocalUnits());

        RateLimitDecision exhausted = limiter.service.tryConsume(key, configuration, 1);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getOutcome());
    }

    /**
     * Storage has room for every refill. Four local units leave a shortfall of two, so the normal
     * batch of five suffices. When the next shortfall exceeds five, storage grants exactly that shortfall.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void partialRefillsSizeThePreferredBatchFromTheShortfall(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(30, 60_000, 5_000, 5);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision first = limiter.service.tryConsume(key, configuration, 1);
        assertEquals(4L, first.getRemainingLocalUnits());
        RateLimitDecision normalBatch = limiter.service.tryConsume(key, configuration, 6);
        assertEquals(RateLimitOutcome.ACCEPTED, normalBatch.getOutcome());
        assertEquals(5L, normalBatch.getGrantedUnits());
        assertEquals(3L, normalBatch.getRemainingLocalUnits());

        RateLimitDecision largerShortfall = limiter.service.tryConsume(key, configuration, 10);
        assertEquals(RateLimitOutcome.ACCEPTED, largerShortfall.getOutcome());
        assertEquals(7L, largerShortfall.getGrantedUnits());
        assertEquals(0L, largerShortfall.getRemainingLocalUnits());
    }

    /**
     * Only one unit is available to refill a two-unit shortfall. The denial leaves all four
     * local units available to a smaller request and the unreserved unit available afterwards.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void rejectedRefillPreservesThePartialLocalLease(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(6, 60_000, 5_000, 5);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        RateLimitDecision first = limiter.service.tryConsume(key, configuration, 1);
        assertEquals(4L, first.getRemainingLocalUnits());
        RateLimitDecision denied = limiter.service.tryConsume(key, configuration, 6);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());

        RateLimitDecision local = limiter.service.tryConsume(key, configuration, 4);
        assertEquals(RateLimitOutcome.ACCEPTED, local.getOutcome());
        assertEquals(0L, local.getGrantedUnits());
        RateLimitDecision lastUnit = limiter.service.tryConsume(key, configuration, 1);
        assertEquals(RateLimitOutcome.ACCEPTED, lastUnit.getOutcome());
        assertEquals(1L, lastUnit.getGrantedUnits());
    }

    /**
     * A grant issued partway through a bucket remains usable for one full bucket duration.
     * At the exclusive expiry the remaining unit must be replaced with a new grant.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void localLeaseExpiresOneBucketDurationAfterItsGrant(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(6, 60_000, 1_000, 3);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        limiter.clock.addMillis(250L);

        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        limiter.clock.addMillis(999L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);

        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(2, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void honorsUnexpiredLocalLeaseForCostAboveReducedLimit(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(limiter.service.tryConsume(key, configuration(10, 60_000, 10_000, 6), 1).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);
        limiter.clock.addMillis(1_000L);

        assertTrue(limiter.service.tryConsume(key, configuration(3, 60_000, 10_000, 6), 4).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void preservesReservationsAfterLimitReductionWhenLocalLeaseExpires(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(limiter.service.tryConsume(key, configuration(10, 60_000, 10_000, 6), 1).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);
        limiter.clock.addMillis(10_001L);

        // All six reserved units still count, including the five unused units in the expired lease.
        RateLimitDecision rejected = limiter.service.tryConsume(key, configuration(5, 60_000, 10_000, 6), 1);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, rejected.getOutcome());
        assertEquals(2, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void increasedLimitAddsOnlyCapacityBeyondExistingConsumption(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(limiter.service.tryConsume(key, configuration(5, 60_000, 10_000, 1), 4).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);
        limiter.clock.addMillis(1_000L);
        RateLimitConfiguration increased = configuration(7, 60_000, 10_000, 1);

        assertTrue(limiter.service.tryConsume(key, increased, 3).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, limiter.service.tryConsume(key, increased, 1).getOutcome());
        assertEquals(3, limiter.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void retainsReservationsThroughLeaseExpiryPlusWindow(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitConfiguration configuration = configuration(2, 60_000, 5_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        limiter.clock.addMillis(4_000L);

        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        limiter.clock.addMillis(4_999L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(1, limiter.storage.acquireCount);

        // The grant at 104s can be used until 109s; its bucket releases at 105s + 65s = 170s.
        limiter.clock.addMillis(56_001L);
        RateLimitDecision retained = limiter.service.tryConsume(key, configuration);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, retained.getOutcome());
        assertEquals(5_000L, retained.getRetryAfterMillis());

        limiter.clock.addMillis(4_999L);
        assertEquals(1L, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());
        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void retryWaitsForEnoughReleasedUnitsRatherThanTheFirstBucketOrPreferredBatch(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration configuration = configuration(10, 10_000, 2_000, 1);
        assertTrue(limiter.service.tryConsume(key, configuration, 2).isAccepted());
        limiter.clock.addMillis(2_000L);
        assertTrue(limiter.service.tryConsume(key, configuration, 2).isAccepted());
        limiter.clock.addMillis(2_000L);
        assertTrue(limiter.service.tryConsume(key, configuration, 5).isAccepted());
        limiter.clock.addMillis(8_000L);
        RateLimitConfiguration largerBatch = configuration(10, 10_000, 2_000, 10);

        // At 112s only one unit is free. Two units release at 114s, two more at 116s.
        RateLimitDecision denied = limiter.service.tryConsume(key, largerBatch, 5);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
        assertEquals(4_000L, denied.getRetryAfterMillis());
        limiter.clock.addMillis(2_000L);
        assertEquals(2_000L, limiter.service.tryConsume(key, largerBatch, 5).getRetryAfterMillis());

        limiter.clock.addMillis(2_000L);
        RateLimitDecision granted = limiter.service.tryConsume(key, largerBatch, 5);
        assertTrue(granted.isAccepted());
        assertEquals(5L, granted.getGrantedUnits());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void retryIncludesReservationsAboveAReducedAllowance(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration original = configuration(10, 10_000, 2_000, 1);
        assertTrue(limiter.service.tryConsume(key, original, 2).isAccepted());
        limiter.clock.addMillis(2_000L);
        assertTrue(limiter.service.tryConsume(key, original, 2).isAccepted());
        limiter.clock.addMillis(2_000L);
        assertTrue(limiter.service.tryConsume(key, original, 5).isAccepted());
        limiter.clock.addMillis(8_000L);
        RateLimitConfiguration reduced = configuration(3, 10_000, 2_000, 1);

        // The releases at 114s and 116s still leave five units reserved against an allowance of three.
        assertEquals(6_000L, limiter.service.tryConsume(key, reduced).getRetryAfterMillis());
        limiter.clock.addMillis(5_999L);
        assertEquals(1L, limiter.service.tryConsume(key, reduced).getRetryAfterMillis());
        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, reduced).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void nonDivisibleWindowRetainsBoundaryBucketUntilExactRelease(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration configuration = configuration(3, 5_500, 2_000, 1);
        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        limiter.clock.addMillis(7_999L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());

        // With a 7.5s horizon the first bucket ends at 102s and releases at 109.5s.
        limiter.clock.addMillis(1_499L);
        assertEquals(1L, limiter.service.tryConsume(key, configuration, 2).getRetryAfterMillis());
        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, configuration, 2).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void reusedRingSlotsDoNotCarryExpiredReservationsAfterAnIdleGap(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration configuration = configuration(3, 5_000, 1_000, 1);
        assertTrue(limiter.service.tryConsume(key, configuration, 3).isAccepted());

        limiter.clock.addMillis(21_000L); // Three complete rotations of the seven-slot ring.
        assertTrue(limiter.service.tryConsume(key, configuration, 2).isAccepted());
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(7_000L, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void negativeTimestampsUseFloorEpochsAndNonNegativeRingSlots(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration configuration = configuration(1, 10, 5, 1);
        limiter.clock.instant = Instant.ofEpochMilli(-1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());

        limiter.clock.addMillis(1L);
        assertEquals(15L, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());
        limiter.clock.addMillis(14L);
        assertEquals(1L, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());
        limiter.clock.addMillis(1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void largeReservationTotalsAndLimitReductionsDoNotOverflowRetryArithmetic(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        RateLimitConfiguration original = configuration(Long.MAX_VALUE, 10_000, 2_000, 1);
        assertTrue(limiter.service.tryConsume(key, original, Long.MAX_VALUE - 1).isAccepted());
        limiter.clock.addMillis(2_000L);
        assertTrue(limiter.service.tryConsume(key, original).isAccepted());

        limiter.clock.addMillis(10_000L);
        RateLimitConfiguration reduced = configuration(3, 10_000, 2_000, 1);
        assertEquals(4_000L, limiter.service.tryConsume(key, reduced, 3).getRetryAfterMillis());
        limiter.clock.addMillis(4_000L);
        assertTrue(limiter.service.tryConsume(key, reduced, 3).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void representableRetryDelayDoesNotOverflowWhenBucketAgeIsLargerThanLongMax(RateLimiterStorageType storageType) {
        TestLimiter limiter = newLimiter(storageType);
        long bucketMillis = Long.MAX_VALUE / 2;
        RateLimitConfiguration configuration = configuration(1, bucketMillis, bucketMillis, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        limiter.clock.instant = Instant.ofEpochMilli(-1L);
        assertTrue(limiter.service.tryConsume(key, configuration).isAccepted());
        assertEquals(Long.MAX_VALUE, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());

        limiter.clock.instant = Instant.ofEpochMilli(bucketMillis + 2);
        RateLimitDecision denied = limiter.service.tryConsume(key, configuration);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
        assertEquals(bucketMillis - 2, denied.getRetryAfterMillis());

        // Check the last millisecond before release without requesting an unrepresentable new lease expiry.
        limiter.clock.instant = Instant.ofEpochMilli(Long.MAX_VALUE - 2);
        assertEquals(1L, limiter.service.tryConsume(key, configuration).getRetryAfterMillis());
    }

    @Test
    void hazelcastMembersShareQuotaWhileConsumingTheirLeasesLocally() {
        String mapName = "rate-limiter-it-" + UUID.randomUUID();
        TestLimiter first = new TestLimiter(hazelcastStorage(firstMember, mapName));
        TestLimiter second = new TestLimiter(hazelcastStorage(secondMember, mapName));
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        assertTrue(second.service.tryConsume(key, configuration).isAccepted());
        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        assertTrue(second.service.tryConsume(key, configuration).isAccepted());
        assertEquals(1, first.storage.acquireCount);
        assertEquals(1, second.storage.acquireCount);

        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, second.service.tryConsume(key, configuration).getOutcome());
        assertEquals(2, first.storage.acquireCount);
        assertEquals(2, second.storage.acquireCount);
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void olderAcquisitionTimestampCannotIgnoreAnAlreadyRecordedReservation(RateLimiterStorageType storageType) {
        List<TestLimiter> limiters = sharedLimiters(storageType);
        TestLimiter first = limiters.get(0);
        TestLimiter second = limiters.get(1);
        RateLimitConfiguration configuration = configuration(1, 60_000, 5_000, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        first.clock.instant = Instant.ofEpochMilli(5_000);
        second.clock.instant = Instant.ofEpochMilli(4_999);

        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        RateLimitDecision denied = second.service.tryConsume(key, configuration);

        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
        assertEquals(70_001L, denied.getRetryAfterMillis(), "Retry is relative to the older caller timestamp");
        second.clock.instant = Instant.ofEpochMilli(74_999);
        assertEquals(1L, second.service.tryConsume(key, configuration).getRetryAfterMillis());
        second.clock.addMillis(1);
        assertTrue(second.service.tryConsume(key, configuration).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void olderPartialGrantCannotOverwriteANewerReservationInTheSameRingSlot(RateLimiterStorageType storageType) {
        List<TestLimiter> limiters = sharedLimiters(storageType);
        TestLimiter first = limiters.get(0);
        TestLimiter second = limiters.get(1);
        RateLimitConfiguration configuration = configuration(5, 60_000, 5_000, 4);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        first.clock.instant = Instant.ofEpochMilli(75_000);
        second.clock.instant = Instant.ofEpochMilli(5_000); // Epochs 15 and 1 alias in the 14-slot ring.

        assertTrue(first.service.tryConsume(key, configuration, 4).isAccepted());
        RateLimitDecision partial = second.service.tryConsume(key, configuration);
        assertEquals(RateLimitOutcome.ACCEPTED, partial.getOutcome());
        assertEquals(1, partial.getGrantedUnits(), "Only one unit remains despite the older caller timestamp");
        assertEquals(0, partial.getRemainingLocalUnits());

        RateLimitDecision denied = first.service.tryConsume(key, configuration);
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, denied.getOutcome());
        assertEquals(70_000L, denied.getRetryAfterMillis());
        assertEquals(140_000L, second.service.tryConsume(key, configuration).getRetryAfterMillis());
        first.clock.instant = Instant.ofEpochMilli(144_999);
        assertEquals(1L, first.service.tryConsume(key, configuration).getRetryAfterMillis());
        first.clock.addMillis(1);
        assertTrue(first.service.tryConsume(key, configuration, 5).isAccepted());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void accountingTimestampAdjustmentDoesNotExtendTheOriginalLeaseExpiry(RateLimiterStorageType storageType) {
        List<TestLimiter> limiters = sharedLimiters(storageType);
        TestLimiter first = limiters.get(0);
        TestLimiter second = limiters.get(1);
        RateLimitConfiguration configuration = configuration(6, 60_000, 5_000, 2);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        first.clock.instant = Instant.ofEpochMilli(5_000);
        second.clock.instant = Instant.ofEpochMilli(4_999);
        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        RateLimitDecision olderGrant = second.service.tryConsume(key, configuration);
        assertEquals(2, olderGrant.getGrantedUnits());
        assertEquals(1, olderGrant.getRemainingLocalUnits());

        second.clock.instant = Instant.ofEpochMilli(9_999); // Original expiry, exclusive.
        RateLimitDecision newGrant = second.service.tryConsume(key, configuration);
        assertEquals(RateLimitOutcome.ACCEPTED, newGrant.getOutcome());
        assertEquals(2, newGrant.getGrantedUnits(), "The older local lease must expire one bucket duration after its original grant");
        assertEquals(1, newGrant.getRemainingLocalUnits());
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void unrepresentableRetryFromAnOlderCallerRaisesADomibusError(RateLimiterStorageType storageType) {
        List<TestLimiter> limiters = sharedLimiters(storageType);
        TestLimiter first = limiters.get(0);
        TestLimiter second = limiters.get(1);
        RateLimitConfiguration configuration = configuration(1, 1, 1, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
        first.clock.instant = Instant.ofEpochMilli(Long.MAX_VALUE - 1);
        second.clock.instant = Instant.ofEpochMilli(-1);
        assertTrue(first.service.tryConsume(key, configuration).isAccepted());

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> second.service.tryConsume(key, configuration));

        assertTrue(failure.getMessage().contains("retry delay overflows"));
        assertTrue(failure.getCause() instanceof ArithmeticException);
    }

    @Test
    void localStorageInstancesKeepIndependentQuotas() {
        TestLimiter first = newLimiter(RateLimiterStorageType.LOCAL);
        TestLimiter second = newLimiter(RateLimiterStorageType.LOCAL);
        RateLimitConfiguration configuration = configuration(1, 60_000, 10_000, 1);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(first.service.tryConsume(key, configuration).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, first.service.tryConsume(key, configuration).getOutcome());
        assertTrue(second.service.tryConsume(key, configuration).isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, second.service.tryConsume(key, configuration).getOutcome());
    }

    private TestLimiter newLimiter(RateLimiterStorageType storageType) {
        RateLimiterStorage storage = storageType == RateLimiterStorageType.LOCAL
                ? new InMemoryRateLimiterStorage()
                : hazelcastStorage(firstMember, "rate-limiter-it-" + UUID.randomUUID());
        return new TestLimiter(storage);
    }

    private List<TestLimiter> sharedLimiters(RateLimiterStorageType storageType) {
        if (storageType == RateLimiterStorageType.LOCAL) {
            InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
            return List.of(new TestLimiter(storage), new TestLimiter(storage));
        }
        String mapName = "rate-limiter-it-" + UUID.randomUUID();
        return List.of(new TestLimiter(hazelcastStorage(firstMember, mapName)),
                new TestLimiter(hazelcastStorage(secondMember, mapName)));
    }

    private HazelcastRateLimiterStorage hazelcastStorage(HazelcastInstance member, String mapName) {
        // These deterministic accounting tests include extreme windows; exercise production map
        // configuration with expiration disabled so elapsed wall time cannot interfere with them.
        return new HazelcastRateLimiterStorage(member, RateLimiterHazelcastMapConfiguration.builder()
                .mapName(mapName).backupCount(1).timeToLiveSeconds(0).maxIdleSeconds(0).build());
    }

    /**
     * Builds a rule whose bucket duration sets both the reservation interval and the local lease lifetime.
     */
    private RateLimitConfiguration configuration(long limit, long windowMillis, long bucketMillis, long leaseBatchUnits) {
        return RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId("test")
                .limit(limit)
                .windowMillis(windowMillis)
                .bucketMillis(bucketMillis)
                .leaseBatchUnits(leaseBatchUnits)
                .maxLeasePercentage(100)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
    }

    private static class TestLimiter {
        private final MutableClock clock = new MutableClock();
        private final CountingStorage storage;
        private final RateLimiterService service;

        private TestLimiter(RateLimiterStorage storage) {
            this.storage = new CountingStorage(storage);
            this.service = new DefaultRateLimiterService(this.storage, clock, 5_000L);
        }
    }

    private static class CountingStorage implements RateLimiterStorage {
        private final RateLimiterStorage delegate;
        private int acquireCount;

        private CountingStorage(RateLimiterStorage delegate) {
            this.delegate = delegate;
        }

        @Override
        public java.util.concurrent.CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(String storageKey, RateLimitConfiguration configuration,
                                                long requestedUnits, long minimumUnits, long nowMillis) {
            acquireCount++;
            return delegate.acquireLeaseAsync(storageKey, configuration, requestedUnits, minimumUnits, nowMillis);
        }
    }

    private static class MutableClock extends Clock {
        private Instant instant = Instant.ofEpochMilli(100_000L);

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }

        private void addMillis(long millis) {
            instant = instant.plusMillis(millis);
        }
    }
}
