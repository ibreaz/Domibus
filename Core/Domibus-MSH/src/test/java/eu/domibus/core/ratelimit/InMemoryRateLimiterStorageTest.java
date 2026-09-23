package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryRateLimiterStorageTest {

    @Test
    void grantsOnlyAvailableUnitsInsideWindow() {
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        RateLimitConfiguration configuration = configuration(5, 10_000, 1_000, 3);

        RateLimitLeaseResult firstLease = storage.acquireLease("key", configuration, 3, 1, 0L);
        RateLimitLeaseResult secondLease = storage.acquireLease("key", configuration, 3, 1, 0L);
        RateLimitLeaseResult thirdLease = storage.acquireLease("key", configuration, 1, 1, 0L);

        assertEquals(3L, firstLease.getGrantedUnits());
        assertEquals(2L, secondLease.getGrantedUnits());
        assertFalse(thirdLease.isGranted());

        RateLimitLeaseResult beforeRelease = storage.acquireLease("key", configuration, 3, 1, 11_999L);
        assertFalse(beforeRelease.isGranted());
        assertEquals(1L, beforeRelease.getRetryAfterMillis());

        RateLimitLeaseResult afterWindow = storage.acquireLease("key", configuration, 3, 1, 12_000L);
        assertTrue(afterWindow.isGranted());
        assertEquals(3L, afterWindow.getGrantedUnits());
    }

    @Test
    void rejectsWhenAvailableUnitsAreBelowRequestCost() {
        InMemoryRateLimiterStorage storage = new InMemoryRateLimiterStorage();
        RateLimitConfiguration configuration = configuration(5, 10_000, 1_000, 3);

        RateLimitLeaseResult firstLease = storage.acquireLease("key", configuration, 3, 3, 0L);
        RateLimitLeaseResult secondLease = storage.acquireLease("key", configuration, 4, 4, 0L);

        assertEquals(3L, firstLease.getGrantedUnits());
        assertFalse(secondLease.isGranted());
    }

    protected RateLimitConfiguration configuration(long limit, long windowMillis, long bucketMillis, long maxLeaseUnits) {
        return RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId("test")
                .limit(limit)
                .windowMillis(windowMillis)
                .bucketMillis(bucketMillis)
                .maxLeaseUnits(maxLeaseUnits)
                .maxLeasePercentage(100)
                .leaseTtlMillis(5_000L)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
    }
}
