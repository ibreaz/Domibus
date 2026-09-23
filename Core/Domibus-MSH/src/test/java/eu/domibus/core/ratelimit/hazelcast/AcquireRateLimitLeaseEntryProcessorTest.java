package eu.domibus.core.ratelimit.hazelcast;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.core.ratelimit.RateLimitLeaseResult;
import eu.domibus.core.ratelimit.RateLimiterClusterState;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AcquireRateLimitLeaseEntryProcessorTest {

    @Test
    void processesLeaseAtomicallyOnMapEntry() {
        RateLimitConfiguration configuration = RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId("test")
                .limit(5L)
                .windowMillis(60_000L)
                .bucketMillis(1_000L)
                .maxLeaseUnits(3L)
                .maxLeasePercentage(100)
                .leaseTtlMillis(5_000L)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
        AbstractMap.SimpleEntry<String, RateLimiterClusterState> entry = new AbstractMap.SimpleEntry<>("key", null);

        RateLimitLeaseResult firstLease = new AcquireRateLimitLeaseEntryProcessor(configuration, 3L, 1L, 0L).process(entry);
        RateLimitLeaseResult secondLease = new AcquireRateLimitLeaseEntryProcessor(configuration, 3L, 1L, 0L).process(entry);
        RateLimitLeaseResult thirdLease = new AcquireRateLimitLeaseEntryProcessor(configuration, 1L, 1L, 0L).process(entry);

        assertEquals(3L, firstLease.getGrantedUnits());
        assertEquals(2L, secondLease.getGrantedUnits());
        assertFalse(thirdLease.isGranted());
        assertEquals(5L, entry.getValue().getReservedUnitsInWindow(0L));
    }
}
