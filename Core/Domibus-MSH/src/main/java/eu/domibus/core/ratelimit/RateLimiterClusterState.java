package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;

import java.io.Serializable;
import java.util.Arrays;

import static eu.domibus.api.ratelimit.RateLimitValidation.requirePositive;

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
 * The accounting horizon is the configured window plus one bucket duration. A reservation remains
 * counted until its bucket end plus this horizon, covering a token consumed near its lease expiry.
 * The ring has ceil(horizon / bucketMillis) + 1 slots so even a partially overlapping boundary
 * bucket cannot be overwritten while its reservations still count.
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
    /** Latest reservation's accounting timestamp; never moves backwards for this state. */
    protected long lastUpdatedMillis;

    public RateLimiterClusterState() {
        // required for serialization
    }

    public static RateLimiterClusterState create(RateLimitConfiguration configuration, long nowMillis) {
        RateLimiterClusterState result = new RateLimiterClusterState();
        result.windowMillis = configuration.getWindowMillis();
        result.bucketMillis = configuration.getBucketMillis();
        final int bucketCount = configuration.getBucketCount();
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
                && bucketEpochs.length == configuration.getBucketCount();
    }

    /**
     * Counts reservations protected by the configured window plus the maximum lease delay.
     */
    public long getReservedUnitsInWindow(long nowMillis) {
        final long accountingMillis = accountingTimestamp(nowMillis);
        final long currentEpoch = Math.floorDiv(accountingMillis, bucketMillis);
        final long oldestAllowedEpoch = oldestAllowedEpoch(accountingMillis);
        long result = 0L;
        for (int i = 0; i < bucketEpochs.length; i++) {
            // Count the window plus one bucket, covering consumption near the end of a lease.
            if (bucketEpochs[i] >= oldestAllowedEpoch && bucketEpochs[i] <= currentEpoch) {
                try {
                    result = Math.addExact(result, reservedUnits[i]);
                } catch (ArithmeticException e) {
                    throw new DomibusRateLimitException("Rate limiter reservation total overflows units", e);
                }
            }
        }
        return result;
    }

    public void reserve(long nowMillis, long units) {
        requirePositive(units, "Reserved units");
        final long accountingMillis = accountingTimestamp(nowMillis);
        final long currentEpoch = Math.floorDiv(accountingMillis, bucketMillis);
        final int slot = Math.floorMod(currentEpoch, bucketEpochs.length);
        if (bucketEpochs[slot] != currentEpoch) {
            // The same slot may have been used by an older epoch, so reset it before recording the current bucket.
            bucketEpochs[slot] = currentEpoch;
            reservedUnits[slot] = 0L;
        }
        try {
            reservedUnits[slot] = Math.addExact(reservedUnits[slot], units);
        } catch (ArithmeticException e) {
            throw new DomibusRateLimitException("Rate limiter bucket reservation overflows units", e);
        }
        lastUpdatedMillis = accountingMillis;
    }

    /**
     * Estimates when enough reservations will expire to admit the minimum grant, not the preferred
     * prefetch batch. Walks the ring in epoch order without sorting or allocating per-bucket objects.
     * Reservations above a reduced allowance must also expire before new capacity is available.
     */
    public long calculateRetryAfterMillis(long nowMillis, long limit, long minimumUnits) {
        if (minimumUnits <= 0 || minimumUnits > limit) {
            throw new DomibusRateLimitException("Minimum grant must be positive and no greater than the allowance");
        }
        long remainingReserved = getReservedUnitsInWindow(nowMillis);
        final long maximumReservedForGrant = limit - minimumUnits;
        if (remainingReserved <= maximumReservedForGrant) {
            return 0L;
        }

        final long accountingMillis = accountingTimestamp(nowMillis);
        final long currentEpoch = Math.floorDiv(accountingMillis, bucketMillis);
        long epoch = oldestAllowedEpoch(accountingMillis);
        while (true) {
            final int slot = Math.floorMod(epoch, bucketEpochs.length);
            if (bucketEpochs[slot] == epoch) {
                remainingReserved -= reservedUnits[slot];
                if (remainingReserved <= maximumReservedForGrant) {
                    return bucketReleaseDelay(epoch, currentEpoch, nowMillis);
                }
            }
            if (epoch == currentEpoch) {
                break;
            }
            epoch++;
        }
        throw new DomibusRateLimitException("Cannot estimate retry delay from rate limiter reservations");
    }

    protected long bucketReleaseDelay(long epoch, long currentEpoch, long nowMillis) {
        try {
            final long accountingMillis = accountingTimestamp(nowMillis);
            final long elapsedInCurrentBucket = Math.floorMod(accountingMillis, bucketMillis);
            final long bucketDistance = currentEpoch - epoch;
            final long delayFromAccountingTime;
            if (bucketDistance == 0) {
                delayFromAccountingTime = Math.addExact(accountingHorizonMillis(), bucketMillis - elapsedInCurrentBucket);
            } else {
                // Subtract time since this bucket's end, avoiding an oversized intermediate bucket age
                // or absolute future timestamp when the final retry delay is still representable.
                final long fullBucketsSinceEnd = Math.multiplyExact(bucketDistance - 1, bucketMillis);
                delayFromAccountingTime = Math.subtractExact(accountingHorizonMillis() - fullBucketsSinceEnd, elapsedInCurrentBucket);
            }
            // Retry remains relative to this caller's original timestamp, even if it is older.
            return Math.addExact(delayFromAccountingTime, Math.subtractExact(accountingMillis, nowMillis));
        } catch (ArithmeticException e) {
            throw new DomibusRateLimitException("Rate limiter retry delay overflows milliseconds", e);
        }
    }

    /**
     * Caller timestamps can arrive out of order or differ between nodes. Keep existing grants
     * visible and prevent an older acquisition from overwriting a newer ring slot. A new grant's
     * lease expiry still uses its original acquisition timestamp, so this cannot extend the lease.
     */
    protected long accountingTimestamp(long nowMillis) {
        return Math.max(nowMillis, lastUpdatedMillis);
    }

    protected long accountingHorizonMillis() {
        return windowMillis + bucketMillis;
    }

    protected long oldestAllowedEpoch(long nowMillis) {
        try {
            return Math.floorDiv(Math.subtractExact(nowMillis, accountingHorizonMillis()), bucketMillis);
        } catch (ArithmeticException e) {
            throw new DomibusRateLimitException("Rate limiter accounting interval overflows milliseconds", e);
        }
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
