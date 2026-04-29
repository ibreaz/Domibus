package eu.domibus.api.ratelimit;

import org.apache.commons.lang3.StringUtils;

import java.io.Serializable;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Immutable configuration for one rate limiter rule.
 * */
public class RateLimitConfiguration implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final long DEFAULT_LEASE_TTL_MILLIS = 5_000L;

    protected final String ruleId;
    protected final long limit;
    protected final long windowMillis;
    protected final long bucketMillis;
    protected final long maxLeaseUnits;
    protected final int maxLeasePercentage;
    protected final long leaseTtlMillis;
    protected final RateLimitCostType costType;
    protected final String configHash;

    protected RateLimitConfiguration(Builder builder) {
        this.ruleId = requireText(builder.ruleId, "ruleId");
        this.limit = requirePositive(builder.limit, "limit");
        this.windowMillis = requirePositive(builder.windowMillis, "windowMillis");
        this.bucketMillis = requirePositive(builder.bucketMillis, "bucketMillis");
        this.maxLeaseUnits = requirePositive(builder.maxLeaseUnits, "maxLeaseUnits");
        this.maxLeasePercentage = requirePercentage(builder.maxLeasePercentage);
        this.leaseTtlMillis = requirePositive(builder.leaseTtlMillis, "leaseTtlMillis");
        this.costType = requireNotNull(builder.costType, "costType");
        if (bucketMillis > windowMillis) {
            throw new DomibusRateLimitException("bucketMillis must not be greater than windowMillis");
        }
        this.configHash = createConfigHash();
    }

    public static Builder builder() {
        return new Builder();
    }

    public long calculateRequestedUnits(long requestCost) {
        requirePositive(requestCost, "requestCost");
        final long percentageLease = Math.max(1L, limit * maxLeasePercentage / 100L);
        final long configuredLease = Math.max(1L, Math.min(maxLeaseUnits, percentageLease));
        return Math.max(requestCost, configuredLease);
    }

    public long calculateLeaseExpiryMillis(long nowMillis) {
        return nowMillis + Math.min(bucketMillis, leaseTtlMillis);
    }

    protected String createConfigHash() {
        return ruleId + "|" + limit + "|" + windowMillis + "|" + bucketMillis + "|" + costType;
    }

    protected static String requireText(String value, String fieldName) {
        if (StringUtils.isBlank(value)) {
            throw new DomibusRateLimitException(fieldName + " is required");
        }
        return value.trim();
    }

    protected static long requirePositive(long value, String fieldName) {
        if (value <= 0) {
            throw new DomibusRateLimitException(fieldName + " must be greater than zero");
        }
        return value;
    }

    protected static int requirePercentage(int value) {
        if (value <= 0 || value > 100) {
            throw new DomibusRateLimitException("maxLeasePercentage must be between 1 and 100");
        }
        return value;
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

    public String getConfigHash() {
        return configHash;
    }

    public static class Builder {

        protected String ruleId;
        protected long limit;
        protected long windowMillis;
        protected long bucketMillis;
        protected long maxLeaseUnits = 1L;
        protected int maxLeasePercentage = 10;
        protected long leaseTtlMillis = DEFAULT_LEASE_TTL_MILLIS;
        protected RateLimitCostType costType = RateLimitCostType.REQUEST_COUNT;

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
