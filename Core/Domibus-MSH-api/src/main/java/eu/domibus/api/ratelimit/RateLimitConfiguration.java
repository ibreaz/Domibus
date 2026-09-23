package eu.domibus.api.ratelimit;

import java.io.Serializable;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.api.ratelimit.RateLimitValidation.requirePercentage;
import static eu.domibus.api.ratelimit.RateLimitValidation.requirePositive;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireText;

/**
 * Immutable configuration for one rate limiter rule.
 * */
public class RateLimitConfiguration implements Serializable {

    private static final long serialVersionUID = 1L;

    protected final String ruleId;
    protected final long limit;
    protected final long windowMillis;
    protected final long bucketMillis;
    protected final int maxBuckets;
    protected final long accountingHorizonMillis;
    protected final int bucketCount;
    protected final long maxLeaseUnits;
    protected final int maxLeasePercentage;
    protected final long leaseTtlMillis;
    protected final RateLimitCostType costType;

    protected RateLimitConfiguration(Builder builder) {
        this.ruleId = requireText(builder.ruleId, "ruleId");
        this.limit = requirePositive(builder.limit, "limit");
        this.windowMillis = requirePositive(builder.windowMillis, "windowMillis");
        this.bucketMillis = requirePositive(builder.bucketMillis, "bucketMillis");
        requirePositive(builder.maxBuckets, "maxBuckets");
        this.maxBuckets = builder.maxBuckets;
        this.maxLeaseUnits = requirePositive(builder.maxLeaseUnits, "maxLeaseUnits");
        this.maxLeasePercentage = requirePercentage(builder.maxLeasePercentage, "maxLeasePercentage");
        this.leaseTtlMillis = requirePositive(builder.leaseTtlMillis, "leaseTtlMillis");
        this.costType = requireNotNull(builder.costType, "costType");
        if (bucketMillis > windowMillis) {
            throw new DomibusRateLimitException("bucketMillis must not be greater than windowMillis");
        }
        if (windowMillis > Long.MAX_VALUE - bucketMillis) {
            throw new DomibusRateLimitException("windowMillis + bucketMillis exceeds the supported accounting horizon");
        }
        this.accountingHorizonMillis = windowMillis + bucketMillis;
        this.bucketCount = calculateBucketCount(accountingHorizonMillis, bucketMillis, maxBuckets);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Calculates the preferred number of units to request when acquiring a new local lease.
     * <p>
     * The prefetch batch is limited by both {@code maxLeaseUnits} and
     * {@code floor(limit * maxLeasePercentage / 100)}, with a minimum of one unit.
     * The result is then raised to {@code requestCost} if needed: batch caps must not prevent a
     * single request from acquiring enough units. For example, with a limit of 1,000, a 10-percent
     * cap and {@code maxLeaseUnits = 20}, a cost of 1 requests 20 units, while a cost of 30 requests 30.
     * <p>
     * This is a preferred batch size, not a grant or an admission decision. Storage may grant fewer
     * units if it can still cover the current request. The service separately handles costs above
     * the rule limit; this method does not clamp such costs to the limit or reject them.
     *
     * @param requestCost positive cost of the current request, in the rule's configured unit
     * @return preferred lease size, always at least {@code requestCost}
     * @throws DomibusRateLimitException if {@code requestCost} is not positive
     */
    public long calculateRequestedUnits(long requestCost) {
        requirePositive(requestCost, "requestCost");
        // Split the multiplication to avoid limit * percentage overflowing before division by 100.
        // Integer division rounds down; keep one unit when the percentage-derived allowance is below one.
        final long percentageLease = Math.max(1L,
                (limit / 100L) * maxLeasePercentage + (limit % 100L) * maxLeasePercentage / 100L);
        // The smaller cap controls prefetching for subsequent requests.
        final long configuredLease = Math.max(1L, Math.min(maxLeaseUnits, percentageLease));
        // A single request can exceed the prefetch caps and must still be covered in full.
        return Math.max(requestCost, configuredLease);
    }

    public long calculateLeaseExpiryMillis(long nowMillis) {
        return nowMillis + Math.min(bucketMillis, leaseTtlMillis);
    }

    /**
     * Calculates the ring-buffer size as {@code ceil(accountingHorizonMillis / bucketMillis) + 1}.
     * <p>
     * The accounting horizon is {@code windowMillis + bucketMillis}. The additional bucket duration
     * protects reservations for tokens consumed near the end of a local lease, whose lifetime is
     * at most one bucket duration. This time allowance is separate from the extra array slot below.
     * <p>
     * Both the oldest overlapping bucket and the current bucket are counted. Their inclusive epoch
     * range can therefore contain one more bucket than the rounded-up horizon duration alone.
     * The extra slot prevents ring wrap-around from overwriting reservations that still count.
     * For example, a 60-second window with 5-second buckets has a 65-second horizon and needs
     * {@code ceil(65 / 5) + 1 = 14} slots. At time 70 seconds, epochs 1 through 14 still count;
     * with only 13 slots, epochs 1 and 14 would map to the same slot.
     * <p>
     * The constructor validates positive inputs and the horizon sum before calling this method.
     * This method validates the resulting count without allocating the state arrays.
     *
     * @param accountingHorizonMillis sliding-window duration plus one bucket duration, in milliseconds
     * @param bucketMillis duration represented by one bucket, in milliseconds
     * @param maxBuckets domain-wide maximum slot count, including the boundary slot
     * @return the validated number of slots required in each accounting-state array
     * @throws DomibusRateLimitException if the count exceeds {@link Integer#MAX_VALUE} or {@code maxBuckets}
     */
    private static int calculateBucketCount(long accountingHorizonMillis, long bucketMillis, int maxBuckets) {
        // Quotient and remainder round up without risking overflow in horizon + bucketMillis - 1.
        long buckets = accountingHorizonMillis / bucketMillis;
        if (accountingHorizonMillis % bucketMillis != 0) {
            buckets++;
        }
        // Check before adding the boundary slot, including when the quotient itself is Long.MAX_VALUE.
        if (buckets >= Integer.MAX_VALUE) {
            throw new DomibusRateLimitException("Rate limiter bucket count exceeds Integer.MAX_VALUE");
        }
        // Keep both ends of the inclusive epoch range in distinct ring slots.
        buckets++;
        // Enforce the configured allocation ceiling against the complete count, including the extra slot.
        if (buckets > maxBuckets) {
            throw new DomibusRateLimitException("Rate limiter bucket count [" + buckets + "] exceeds maxBuckets [" + maxBuckets + "]");
        }
        return (int) buckets;
    }

    public String getRuleId() {
        return ruleId;
    }

    public long getLimit() {
        return limit;
    }

    public long getWindowMillis() {
        return windowMillis;
    }

    public long getBucketMillis() {
        return bucketMillis;
    }

    /**
     * Returns the required domain-wide ceiling on slots per accounting state, not part of its identity.
     */
    public int getMaxBuckets() {
        return maxBuckets;
    }

    /**
     * Returns windowMillis + bucketMillis, retaining reservations for the maximum permitted lease delay.
     */
    public long getAccountingHorizonMillis() {
        return accountingHorizonMillis;
    }

    /**
     * Returns ceil(accountingHorizonMillis / bucketMillis) + 1, validated before state allocation.
     * The extra slot preserves a boundary bucket until it leaves the accounting horizon.
     */
    public int getBucketCount() {
        return bucketCount;
    }

    public long getMaxLeaseUnits() {
        return maxLeaseUnits;
    }

    public int getMaxLeasePercentage() {
        return maxLeasePercentage;
    }

    public long getLeaseTtlMillis() {
        return leaseTtlMillis;
    }

    public RateLimitCostType getCostType() {
        return costType;
    }

    public static class Builder {

        protected String ruleId;
        protected long limit;
        protected long windowMillis;
        protected long bucketMillis;
        protected int maxBuckets;
        protected long maxLeaseUnits;
        protected int maxLeasePercentage;
        protected long leaseTtlMillis;
        protected RateLimitCostType costType;

        public Builder ruleId(String ruleId) {
            this.ruleId = ruleId;
            return this;
        }

        public Builder limit(long limit) {
            this.limit = limit;
            return this;
        }

        public Builder windowMillis(long windowMillis) {
            this.windowMillis = windowMillis;
            return this;
        }

        public Builder bucketMillis(long bucketMillis) {
            this.bucketMillis = bucketMillis;
            return this;
        }

        /**
         * Sets the required positive domain ceiling; the builder supplies no default.
         */
        public Builder maxBuckets(int maxBuckets) {
            this.maxBuckets = maxBuckets;
            return this;
        }

        public Builder maxLeaseUnits(long maxLeaseUnits) {
            this.maxLeaseUnits = maxLeaseUnits;
            return this;
        }

        public Builder maxLeasePercentage(int maxLeasePercentage) {
            this.maxLeasePercentage = maxLeasePercentage;
            return this;
        }

        public Builder leaseTtlMillis(long leaseTtlMillis) {
            this.leaseTtlMillis = leaseTtlMillis;
            return this;
        }

        public Builder costType(RateLimitCostType costType) {
            this.costType = costType;
            return this;
        }

        public RateLimitConfiguration build() {
            return new RateLimitConfiguration(this);
        }
    }
}
