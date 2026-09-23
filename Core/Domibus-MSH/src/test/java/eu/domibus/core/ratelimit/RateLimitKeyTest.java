package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitKeyTest {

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
    void storageKeyContainsReadableConfigurationFields() {
        RateLimitConfiguration configuration = RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId("test")
                .limit(50)
                .windowMillis(300_000)
                .bucketMillis(5_000)
                .maxLeaseUnits(10)
                .maxLeasePercentage(100)
                .leaseTtlMillis(5_000)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
        RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);

        assertEquals("tenant=default;type=rateLimiter;direction=receiving;global=true;rule=test;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT", key.toStorageKey(configuration));
    }
}
