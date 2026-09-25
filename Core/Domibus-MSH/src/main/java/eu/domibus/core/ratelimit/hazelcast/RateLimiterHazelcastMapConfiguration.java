package eu.domibus.core.ratelimit.hazelcast;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNonNegative;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.api.ratelimit.RateLimitValidation.requireText;

/**
 * Hazelcast map settings for the rate limiter state map.
 * */
public class RateLimiterHazelcastMapConfiguration {

    protected final String mapName;
    protected final int timeToLiveSeconds;
    protected final int maxIdleSeconds;
    protected final int backupCount;

    protected RateLimiterHazelcastMapConfiguration(Builder builder) {
        this.mapName = requireText(builder.mapName, "mapName");
        this.timeToLiveSeconds = requireNonNegative(builder.timeToLiveSeconds, "timeToLiveSeconds");
        this.maxIdleSeconds = requireNonNegative(builder.maxIdleSeconds, "maxIdleSeconds");
        this.backupCount = requireNonNegative(builder.backupCount, "backupCount");
        if (backupCount != 1) {
            throw new DomibusRateLimitException("Rate limiter Hazelcast backupCount must be 1");
        }
        if (maxIdleSeconds == 1) {
            throw new DomibusRateLimitException("Rate limiter Hazelcast maxIdleSeconds must be 0 or at least 2");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Ensures both expiration policies retain a rule's full bucket-rounded reservation history.
     * Zero disables the corresponding expiration policy. The required finite duration is
     * {@code ceil((windowMillis + 2 * bucketMillis) / 1000) + 1} seconds: the extra second covers
     * Hazelcast's second-resolution record timestamps. For a five-minute window and five-second
     * buckets, finite TTL and max-idle settings must therefore be at least 311 seconds.
     * <p>
     * The two bucket allowances cover different delays:
     * <ul>
     * <li>Leasing: tokens may be consumed after reservation, for up to
     * {@code min(bucketMillis, leaseTtlMillis)}. The accounting horizon is therefore
     * {@code H = windowMillis + bucketMillis}.</li>
     * <li>Aggregation: individual reservation timestamps are not stored. The entire bucket remains
     * counted until {@code bucketEnd + H}, adding up to another bucket duration for a reservation
     * made at the bucket's start.</li>
     * </ul>
     * Thus, the maximum retention from a reservation timestamp is
     * {@code bucketMillis + H = windowMillis + 2 * bucketMillis}; a token does not receive two leases.
     * <p>
     * Example, using seconds relative to a bucket boundary: with a 300-second window and 5-second
     * buckets, reservations in {@code [0, 5)} can include tokens consumed just before second 10
     * when the lease TTL permits a full bucket duration. Their 300-second windows can extend to
     * just before second 310. Keep the whole bucket until second 310, including reservations made
     * at second 0. Rounding to seconds and adding the timestamp-precision margin gives 311 seconds.
     * Shorter leases do not reduce this conservative bound.
     * <p>
     * Expiring the map entry earlier would erase reservations still counted by the limiter and
     * allow a fresh quota prematurely. Keeping the entry longer does not extend bucket accounting:
     * expired buckets stop counting independently of map-entry cleanup.
     * <p>
     * Validate every rule sharing the map, including newly supplied configurations before acquiring
     * a lease. Lease TTL is deliberately excluded, so reducing it cannot shorten earlier retention.
     *
     * @param configuration rule whose reservation history must be retained
     * @throws DomibusRateLimitException if the configuration is null or either enabled expiration
     *                                  policy is shorter than the required retention
     */
    public void validateRetention(RateLimitConfiguration configuration) {
        requireNotNull(configuration, "configuration");
        final long horizon = configuration.getAccountingHorizonMillis();
        final long bucket = configuration.getBucketMillis();
        // Sum whole seconds and remainders separately: horizon + bucket may overflow a long.
        final long requiredSeconds = horizon / 1000L + bucket / 1000L
                + (horizon % 1000L + bucket % 1000L + 999L) / 1000L + 1L;
        validateExpiration(timeToLiveSeconds, "ttlSeconds", requiredSeconds, configuration.getRuleId());
        validateExpiration(maxIdleSeconds, "maxIdleSeconds", requiredSeconds, configuration.getRuleId());
    }

    private void validateExpiration(int seconds, String property, long requiredSeconds, String ruleId) {
        if (seconds != 0 && seconds < requiredSeconds) {
            throw new DomibusRateLimitException("Rate limiter Hazelcast map [" + mapName + "] " + property
                    + " must be 0 or at least [" + requiredSeconds + "] seconds for rule [" + ruleId + "]");
        }
    }

    public String getMapName() {
        return mapName;
    }

    public int getTimeToLiveSeconds() {
        return timeToLiveSeconds;
    }

    public int getMaxIdleSeconds() {
        return maxIdleSeconds;
    }

    public int getBackupCount() {
        return backupCount;
    }

    public static class Builder {

        protected String mapName;
        protected Integer timeToLiveSeconds;
        protected Integer maxIdleSeconds;
        protected Integer backupCount;

        public Builder mapName(String mapName) {
            this.mapName = mapName;
            return this;
        }

        public Builder timeToLiveSeconds(int timeToLiveSeconds) {
            this.timeToLiveSeconds = timeToLiveSeconds;
            return this;
        }

        public Builder maxIdleSeconds(int maxIdleSeconds) {
            this.maxIdleSeconds = maxIdleSeconds;
            return this;
        }

        public Builder backupCount(int backupCount) {
            this.backupCount = backupCount;
            return this;
        }

        public RateLimiterHazelcastMapConfiguration build() {
            return new RateLimiterHazelcastMapConfiguration(this);
        }
    }
}
