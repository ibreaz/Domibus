package eu.domibus.core.ratelimit;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.core.ratelimit.hazelcast.HazelcastRateLimiterStorage;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfigurationProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static eu.domibus.api.ratelimit.RateLimitDirection.RECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises configured rule evaluation with measured payload sizes. Domain properties select a global
 * message-count rule and a sender-specific byte rule. A fixed clock keeps their quota windows open.
 *
 * @author Ionut Breaz
 */
class RateLimiterRequestCostIT extends AbstractRateLimiterIT {

    private static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    private static final String PAYLOAD_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingPayload";

    private static final Map<String, String> BLUE_PARTY = Map.of("partyFrom", "domibus-blue");

    private static HazelcastInstance member;

    @Autowired
    private RateLimiterHazelcastMapConfigurationProvider rateLimiterHazelcastMapConfigurationProvider;

    /** Starts one real member to exercise the same Hazelcast acquisition command used by Domibus. */
    @BeforeAll
    static void startMember() {
        Config config = memberConfiguration("rate-limiter-cost-it-" + UUID.randomUUID());
        member = Hazelcast.newHazelcastInstance(config);
    }

    /** Releases the member and the independent maps used by this class. */
    @AfterAll
    static void stopMember() {
        if (member != null) {
            member.shutdown();
        }
    }

    /** Each count lease reserves one message so the quota boundary is visible on the next call. */
    @BeforeEach
    void setUp() {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        changeProperty(RECEIVING_RULE + ".lease.batch.units", "1");
    }

    /** Three 2,000-byte messages exhaust a three-message limit while the byte rule still has capacity. */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void requestCountRuleChargesOneUnitPerMessageWhateverItsPayloadSize(RateLimiterStorageType storageType) {
        changeProperty(RECEIVING_RULE + ".limit", "3");
        definePayloadRule(1_000_000);
        ConfiguredRateLimiterService service = configuredService(storageType);

        for (int message = 1; message <= 3; message++) {
            RateLimiterEvaluationResult result = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, 2_000);
            assertTrue(result.isAccepted(), "Both rules must admit message " + message);
            assertEquals(List.of("receivingPayload", "receivingGlobal"), result.getDecisions().stream()
                    .map(RateLimitDecision::getRuleId).toList());
        }

        RateLimiterEvaluationResult fourth = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, 2_000);
        assertFalse(fourth.isAccepted());
        assertEquals("receivingGlobal", fourth.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, fourth.getRejectedDecision().getOutcome());
    }

    /** Exact byte charges fill the payload quota. A known empty message can still consume the last count. */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void payloadSizeRuleChargesTheExactPayloadBytes(RateLimiterStorageType storageType) {
        changeProperty(RECEIVING_RULE + ".limit", "4");
        definePayloadRule(5_000);
        ConfiguredRateLimiterService service = configuredService(storageType);

        for (long payloadBytes : new long[]{2_000, 2_000, 1_000}) {
            RateLimiterEvaluationResult result = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, payloadBytes);
            assertTrue(result.isAccepted());
        }

        RateLimiterEvaluationResult oneByteMore = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, 1);
        assertFalse(oneByteMore.isAccepted());
        assertEquals("receivingPayload", oneByteMore.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, oneByteMore.getRejectedDecision().getOutcome());

        RateLimiterEvaluationResult emptyMessage = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, 0);
        assertTrue(emptyMessage.isAccepted());
        RateLimiterEvaluationResult nextEmptyMessage = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY, 0);
        assertFalse(nextEmptyMessage.isAccepted());
        assertEquals("receivingGlobal", nextEmptyMessage.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, nextEmptyMessage.getRejectedDecision().getOutcome());
    }

    /**
     * An empty payload and a failed measurement each leave an existing byte lease available to the next
     * measured request. Both current-domain overloads use the same quota as the explicit-domain call.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void emptyAndUnmeasuredPayloadsPreservePrefetchedBytes(RateLimiterStorageType storageType) {
        changeProperty(RECEIVING_RULE + ".costType", "PAYLOAD_SIZE");
        configureReceivingQuotaAsOneLease(6);
        ConfiguredRateLimiterService service = configuredService(storageType);

        RateLimiterEvaluationResult first = service.tryConsume(RECEIVING, Map.of(), 2);
        assertTrue(first.isAccepted());
        assertEquals(4L, first.getDecisions().get(0).getRemainingLocalUnits());

        RateLimiterEvaluationResult empty = service.tryConsume(RECEIVING, Map.of(), 0);
        assertTrue(empty.isAccepted());
        DomibusRateLimitException missing = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(RECEIVING, Map.of()));
        assertTrue(missing.getMessage().contains("receivingGlobal"));

        RateLimiterEvaluationResult lastFourBytes = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 4);
        assertTrue(lastFourBytes.isAccepted());
        assertEquals(0L, lastFourBytes.getDecisions().get(0).getGrantedUnits());
        RateLimiterEvaluationResult exhausted = service.tryConsume(RECEIVING, Map.of(), 1);
        assertFalse(exhausted.isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getRejectedDecision().getOutcome());
    }

    /**
     * Switching a live receiving rule from message counts to bytes starts fresh byte quota. The earlier
     * count lease and its reservation still exist when the same service evaluates the changed rule.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageType.class)
    void changingCountRuleToBytesStartsASeparateByteQuota(RateLimiterStorageType storageType) {
        configureReceivingQuotaAsOneLease(3);
        ConfiguredRateLimiterService service = configuredService(storageType);

        RateLimiterEvaluationResult counted = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 4);
        assertTrue(counted.isAccepted());
        assertEquals(2L, counted.getDecisions().get(0).getRemainingLocalUnits());

        changeProperty(RECEIVING_RULE + ".costType", "PAYLOAD_SIZE");
        RateLimiterEvaluationResult twoBytes = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 2);
        assertTrue(twoBytes.isAccepted());
        assertEquals(3L, twoBytes.getDecisions().get(0).getGrantedUnits());
        assertEquals(1L, twoBytes.getDecisions().get(0).getRemainingLocalUnits());
        RateLimiterEvaluationResult lastByte = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 1);
        assertTrue(lastByte.isAccepted());
        RateLimiterEvaluationResult exhausted = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 1);
        assertFalse(exhausted.isAccepted());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, exhausted.getRejectedDecision().getOutcome());
    }

    /**
     * Omitted size matters only when the matching byte rule is reached. Earlier count debits are retained
     * on an input error, so an exhausted count rule can reject before a later byte rule needs a measurement.
     */
    @Test
    void missingMeasurementIsAnInputErrorOnlyWhenAByteRuleIsReached() {
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        changeProperty(RECEIVING_RULE + ".priority", "0");
        changeProperty(RECEIVING_RULE + ".limit", "2");
        definePayloadRule(5_000);
        ConfiguredRateLimiterService service = configuredService();

        RateLimiterEvaluationResult countOnly = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of());
        assertTrue(countOnly.isAccepted());
        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY));
        assertFalse(failure instanceof DomibusRateLimitStorageException);
        assertTrue(failure.getMessage().contains("Payload size"));
        assertTrue(failure.getMessage().contains("receivingPayload"));

        RateLimiterEvaluationResult countExhausted = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, BLUE_PARTY);
        assertFalse(countExhausted.isAccepted());
        assertEquals(1, countExhausted.getDecisions().size());
        assertEquals("receivingGlobal", countExhausted.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, countExhausted.getRejectedDecision().getOutcome());
    }

    /**
     * A zero-byte check needs no grant, even during an outage. An interrupted caller still receives
     * cancellation under ALLOW. Clear the test thread's interrupt flag before shared Spring cleanup.
     */
    @Test
    void zeroBytesNeedsNoAcquisitionAndHonorsCancellation() {
        changeProperty(RECEIVING_RULE + ".costType", "PAYLOAD_SIZE");
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        AtomicInteger acquisitions = new AtomicInteger();
        RateLimiterStorage unavailableStorage = (key, configuration, requested, minimum, now) -> {
            acquisitions.incrementAndGet();
            throw new DomibusRateLimitStorageException("Storage unavailable", null);
        };
        DefaultRateLimiterService limiter = new DefaultRateLimiterService(unavailableStorage, FIXED_CLOCK, 1000L);
        ConfiguredRateLimiterService service = configuredService(limiter);

        RateLimiterEvaluationResult result = service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 0);
        assertTrue(result.isAccepted());
        assertEquals(1, result.getDecisions().size());
        RateLimitDecision decision = result.getDecisions().get(0);
        assertEquals(RateLimitOutcome.ACCEPTED, decision.getOutcome());
        assertEquals("receivingGlobal", decision.getRuleId());
        assertEquals(0, decision.getGrantedUnits());
        assertNull(decision.getRetryAfterMillis());

        Thread.currentThread().interrupt();
        try {
            assertThrows(DomibusRateLimitCancellationException.class,
                    () -> service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of(), 0));
            assertThrows(DomibusRateLimitCancellationException.class,
                    () -> service.tryConsume(DEFAULT_DOMAIN, RECEIVING, Map.of()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, acquisitions.get());
    }

    /** Creates an isolated quota for each invocation, using the domain's configured Hazelcast map settings. */
    private ConfiguredRateLimiterService configuredService(RateLimiterStorageType storageType) {
        if (storageType == RateLimiterStorageType.LOCAL) {
            return configuredService();
        }
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE, storageType.getKey());
        changeProperty(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME, "cost-" + UUID.randomUUID());
        changeProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "10000");
        RateLimiterHazelcastMapConfiguration settings =
                rateLimiterHazelcastMapConfigurationProvider.getConfiguration(DEFAULT_DOMAIN);
        HazelcastRateLimiterStorage storage = new HazelcastRateLimiterStorage(member, settings);
        DefaultRateLimiterService limiter = new DefaultRateLimiterService(storage, FIXED_CLOCK, 10000L);
        return configuredService(storageType, limiter);
    }

    /** The first acquisition reserves the full allowance so a later call can use only its unspent units. */
    private void configureReceivingQuotaAsOneLease(long limit) {
        String units = Long.toString(limit);
        changeProperty(RECEIVING_RULE + ".limit", units);
        changeProperty(RECEIVING_RULE + ".lease.batch.units", units);
        changeProperty(RECEIVING_RULE + ".max.lease.percentage", "100");
    }

    /** Uses one-byte batches so each positive message reserves exactly its measured size. */
    private void definePayloadRule(long limitBytes) {
        changeProperty(PAYLOAD_RULE, "Receiving payload quota");
        changeProperty(PAYLOAD_RULE + ".direction", "receiving");
        changeProperty(PAYLOAD_RULE + ".match", "[partyFrom=domibus-blue]");
        changeProperty(PAYLOAD_RULE + ".costType", "PAYLOAD_SIZE");
        changeProperty(PAYLOAD_RULE + ".limit", Long.toString(limitBytes));
        changeProperty(PAYLOAD_RULE + ".lease.batch.units", "1");
        changeProperty(PAYLOAD_RULE + ".enabled", "true");
    }
}
