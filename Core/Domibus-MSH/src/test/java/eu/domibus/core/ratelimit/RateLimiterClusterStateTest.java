package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimiterClusterStateTest {

    @Test
    void countsOnlyBucketsInsideAccountingHorizon() {
        RateLimitConfiguration configuration = configuration(10, 5_000, 1_000);
        RateLimiterClusterState state = RateLimiterClusterState.create(configuration, 0L);

        state.reserve(0L, 2L);
        state.reserve(1_000L, 3L);

        assertEquals(5L, state.getReservedUnitsInWindow(2_000L));
        assertEquals(5L, state.getReservedUnitsInWindow(6_999L));
        assertEquals(3L, state.getReservedUnitsInWindow(7_000L));
        assertEquals(3L, state.getReservedUnitsInWindow(7_999L));
        assertEquals(0L, state.getReservedUnitsInWindow(8_000L));
    }

    @Test
    void reusesRingBufferSlotAndClearsStaleUnits() {
        RateLimitConfiguration configuration = configuration(10, 2_000, 1_000);
        RateLimiterClusterState state = RateLimiterClusterState.create(configuration, 0L);

        state.reserve(0L, 2L);
        state.reserve(4_000L, 4L);

        assertEquals(4L, state.getReservedUnitsInWindow(4_000L));
    }

    protected RateLimitConfiguration configuration(long limit, long windowMillis, long bucketMillis) {
        return RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId("test")
                .limit(limit)
                .windowMillis(windowMillis)
                .bucketMillis(bucketMillis)
                .maxLeaseUnits(limit)
                .maxLeasePercentage(100)
                .leaseTtlMillis(5_000L)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
    }
}
