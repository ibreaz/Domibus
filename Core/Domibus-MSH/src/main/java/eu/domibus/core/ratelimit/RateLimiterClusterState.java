package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;

import java.io.Serializable;
import java.util.Arrays;

/**
 * Compact cluster-wide state for one rate-limiter key.
 * <p>
 * The state is designed to be stored as the value of a Hazelcast map entry. It does not keep
 * individual request timestamps. Instead, it keeps aggregate reservations in fixed-size time
 * buckets. Each bucket slot stores the epoch it currently represents and the number of units
 * reserved in that epoch.
 * <p>
 * The bucket arrays are used as a ring buffer. A physical slot can be reused by many different
 * time epochs, so {@link #bucketEpochs} is required to distinguish current data from stale data
 * left in the slot after wrap-around.
 * <p>
 * Reservations represent leased capacity, not necessarily already processed requests. When a node
 * obtains a local token lease, the leased units are recorded here immediately so other cluster
 * nodes see the capacity as reserved and cannot overshoot the configured limit.
 * <p>
 * The configuration identity is intentionally not duplicated in this value. Domibus encodes the
 * readable rule and structural configuration fields in the Hazelcast/storage key, so a relevant
 * configuration change uses a different map entry.
 */
public class RateLimiterClusterState implements Serializable {

    private static final long serialVersionUID = 1L;

    protected long windowMillis;
    protected long bucketMillis;
    protected long[] bucketEpochs;
    protected long[] reservedUnits;
    protected long lastUpdatedMillis;

    public RateLimiterClusterState() {
        // required for serialization
    }

    public static RateLimiterClusterState create(RateLimitConfiguration configuration, long nowMillis) {
        RateLimiterClusterState result = new RateLimiterClusterState();
        result.windowMillis = configuration.getWindowMillis();
        result.bucketMillis = configuration.getBucketMillis();
        final int bucketCount = calculateBucketCount(configuration.getWindowMillis(), configuration.getBucketMillis());
        result.bucketEpochs = new long[bucketCount];
        result.reservedUnits = new long[bucketCount];
        Arrays.fill(result.bucketEpochs, Long.MIN_VALUE);
        result.lastUpdatedMillis = nowMillis;
        return result;
    }

    public boolean matches(RateLimitConfiguration configuration) {
        return configuration.getWindowMillis() == windowMillis
                && configuration.getBucketMillis() == bucketMillis
                && bucketEpochs != null
                && reservedUnits != null
                && bucketEpochs.length == reservedUnits.length
                && bucketEpochs.length == calculateBucketCount(configuration.getWindowMillis(), configuration.getBucketMillis());
    }

    public long getReservedUnitsInWindow(long nowMillis) {
        final long currentEpoch = nowMillis / bucketMillis;
        final long oldestAllowedEpoch = (nowMillis - windowMillis) / bucketMillis;
        long result = 0L;
        for (int i = 0; i < bucketEpochs.length; i++) {
            // Ring-buffer slots can contain older epochs after wrap-around; count only the active sliding window.
            if (bucketEpochs[i] >= oldestAllowedEpoch && bucketEpochs[i] <= currentEpoch) {
                result += reservedUnits[i];
            }
        }
        return result;
    }

    public void reserve(long nowMillis, long units) {
        final long currentEpoch = nowMillis / bucketMillis;
        final int slot = Math.floorMod(currentEpoch, bucketEpochs.length);
        if (bucketEpochs[slot] != currentEpoch) {
            // The same slot may have been used by an older epoch, so reset it before recording the current bucket.
            bucketEpochs[slot] = currentEpoch;
            reservedUnits[slot] = 0L;
        }
        reservedUnits[slot] += units;
        lastUpdatedMillis = nowMillis;
    }

    public long calculateRetryAfterMillis(long nowMillis) {
        final long oldestAllowedEpoch = (nowMillis - windowMillis) / bucketMillis;
        long oldestEpochWithReservations = Long.MAX_VALUE;
        for (int i = 0; i < bucketEpochs.length; i++) {
            if (bucketEpochs[i] >= oldestAllowedEpoch && reservedUnits[i] > 0) {
                oldestEpochWithReservations = Math.min(oldestEpochWithReservations, bucketEpochs[i]);
            }
        }
        if (oldestEpochWithReservations == Long.MAX_VALUE) {
            return bucketMillis;
        }
        final long oldestBucketEndMillis = (oldestEpochWithReservations + 1) * bucketMillis;
        final long retryAtMillis = oldestBucketEndMillis + windowMillis;
        return Math.max(1L, retryAtMillis - nowMillis);
    }

    protected static int calculateBucketCount(long windowMillis, long bucketMillis) {
        // Ceiling division is required when the window is not an exact multiple of the bucket size.
        // The extra slot prevents the ring buffer from overwriting a boundary bucket that can still
        // be counted in the sliding window.
        final long bucketCount = ((windowMillis + bucketMillis - 1) / bucketMillis) + 1;
        if (bucketCount > Integer.MAX_VALUE) {
            throw new DomibusRateLimitException("Too many buckets for rate limiter configuration");
        }
        return (int) bucketCount;
    }

    public long getWindowMillis() {
        return windowMillis;
    }

    public long getBucketMillis() {
        return bucketMillis;
    }

    public long[] getBucketEpochs() {
        return bucketEpochs;
    }

    public long[] getReservedUnits() {
        return reservedUnits;
    }

    public long getLastUpdatedMillis() {
        return lastUpdatedMillis;
    }
}
