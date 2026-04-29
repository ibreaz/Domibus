package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultRateLimiterServiceTest {

    @Test
    void consumesLocalLeaseBeforeAskingStorageAgain() {
        CountingStorage storage = new CountingStorage();
        MutableClock clock = new MutableClock();
        DefaultRateLimiterService service = new DefaultRateLimiterService(storage, clock);
        RateLimitConfiguration configuration = configuration(5, 60_000, 10_000, 2, 5_000);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(service.tryConsume(key, configuration).isAccepted());
        assertTrue(service.tryConsume(key, configuration).isAccepted());
        assertTrue(service.tryConsume(key, configuration).isAccepted());
        assertTrue(service.tryConsume(key, configuration).isAccepted());
        assertTrue(service.tryConsume(key, configuration).isAccepted());
        RateLimitDecision rejected = service.tryConsume(key, configuration);

        assertFalse(rejected.isAccepted());
        assertEquals(4, storage.acquireCount);
    }

    @Test
    void expiredLocalLeaseIsNotConsumed() {
        CountingStorage storage = new CountingStorage();
        MutableClock clock = new MutableClock();
        DefaultRateLimiterService service = new DefaultRateLimiterService(storage, clock);
        RateLimitConfiguration configuration = configuration(5, 60_000, 1_000, 2, 5_000);
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertTrue(service.tryConsume(key, configuration).isAccepted());
        clock.addMillis(1_001L);
        assertTrue(service.tryConsume(key, configuration).isAccepted());

        assertEquals(2, storage.acquireCount);
    }

    @Test
    void readableStorageKeyContainsConfiguredDimensions() {
        RateLimitKey key = RateLimitKey.builder(RateLimitDirection.RECEIVING)
                .tenant("default")
                .dimension("partyFrom", "EO1")
                .dimension("service", "SubmitInvoice")
                .dimension("action", "Create")
                .build();

        assertEquals("tenant=default;type=rateLimiter;direction=receiving;partyFrom=EO1;service=SubmitInvoice;action=Create", key.toStorageKey());
    }

    @Test
    void localLeaseKeyContainsReadableConfigurationFields() {
        DefaultRateLimiterService service = new DefaultRateLimiterService(new InMemoryRateLimiterStorage(), new MutableClock());
        RateLimitConfiguration configuration = configuration(50, 300_000, 5_000, 10, 5_000);

        String result = service.createLocalLeaseKey("tenant=default;type=rateLimiter;direction=receiving;global=true", configuration);

        assertEquals("tenant=default;type=rateLimiter;direction=receiving;global=true;rule=test;limit=50;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT", result);
    }

    protected RateLimitConfiguration configuration(long limit, long windowMillis, long bucketMillis, long maxLeaseUnits, long leaseTtlMillis) {
        return RateLimitConfiguration.builder()
                .ruleId("test")
                .limit(limit)
                .windowMillis(windowMillis)
                .bucketMillis(bucketMillis)
                .maxLeaseUnits(maxLeaseUnits)
                .maxLeasePercentage(100)
                .leaseTtlMillis(leaseTtlMillis)
                .build();
    }

    static class CountingStorage extends InMemoryRateLimiterStorage {
        int acquireCount;

        @Override
        public RateLimitLeaseResult acquireLease(String storageKey, RateLimitConfiguration configuration, long requestedUnits, long minimumUnits, long nowMillis) {
            acquireCount++;
            return super.acquireLease(storageKey, configuration, requestedUnits, minimumUnits, nowMillis);
        }
    }

    static class MutableClock extends Clock {
        Instant instant = Instant.ofEpochMilli(0L);

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }

        void addMillis(long millis) {
            instant = instant.plusMillis(millis);
        }
    }
}
