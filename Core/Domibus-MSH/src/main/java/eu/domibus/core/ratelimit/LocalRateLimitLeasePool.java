package eu.domibus.core.ratelimit;

import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Unspent units for one limiter key, grouped by their original exclusive expiry. The per-key monitor
 * protects both the shared pool and any pools held by individual callers. Moving units between
 * these pools changes local ownership without creating or refunding a storage reservation.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
final class LocalRateLimitLeasePool {

    private final NavigableMap<Long, Long> unitsByExpiry = new TreeMap<>();

    private long remainingUnits;

    /**
     * Publishes a positive storage grant while its original expiry is still in the future.
     * A response arriving at or after expiry contributes no units.
     */
    void addGrant(long grantedUnits, long expiresAtMillis, long nowMillis) {
        discardExpired(nowMillis);
        if (expiresAtMillis > nowMillis) {
            addUnits(grantedUnits, expiresAtMillis);
        }
    }

    /** Returns the balance at the supplied time, discarding leases that reached their expiry. */
    long availableUnits(long nowMillis) {
        discardExpired(nowMillis);
        return remainingUnits;
    }

    /**
     * Consumes a positive request cost from the earliest-expiring leases. A shortfall leaves
     * every still-valid unit available for a hold or for a smaller request.
     */
    boolean tryConsume(long requestCost, long nowMillis) {
        if (availableUnits(nowMillis) < requestCost) {
            return false;
        }
        takeEarliestUnits(requestCost, null);
        return true;
    }

    /**
     * Moves up to the specified number of valid units into a distinct pool for this key.
     * Each transferred portion keeps its original deadline.
     */
    void transferUpTo(long units, LocalRateLimitLeasePool destination, long nowMillis) {
        final long available = availableUnits(nowMillis);
        final long transferred = Math.min(units, available);
        destination.discardExpired(nowMillis);
        takeEarliestUnits(transferred, destination);
    }

    /** Moves all valid units to the destination, emptying this pool even if some units expired. */
    void transferAllTo(LocalRateLimitLeasePool destination, long nowMillis) {
        transferUpTo(Long.MAX_VALUE, destination, nowMillis);
    }

    /** Adds valid units already reserved for this key. Grants with the same expiry can share one balance. */
    private void addUnits(long units, long expiresAtMillis) {
        unitsByExpiry.merge(expiresAtMillis, units, Long::sum);
        remainingUnits += units;
    }

    /** Drops each expired balance once. Unspent reservations age out independently in storage. */
    private void discardExpired(long nowMillis) {
        while (!unitsByExpiry.isEmpty() && unitsByExpiry.firstKey() <= nowMillis) {
            remainingUnits -= unitsByExpiry.pollFirstEntry().getValue();
        }
    }

    /**
     * Takes an amount already verified to be available, starting at the nearest deadline.
     * A destination takes ownership of the units. With no destination the units are spent.
     */
    private void takeEarliestUnits(long units, LocalRateLimitLeasePool destination) {
        long unitsToTake = units;
        while (unitsToTake > 0) {
            final Long expiry = unitsByExpiry.firstKey();
            final long balance = unitsByExpiry.get(expiry);
            final long taken = Math.min(unitsToTake, balance);
            if (taken == balance) {
                unitsByExpiry.remove(expiry);
            } else {
                unitsByExpiry.put(expiry, balance - taken);
            }
            if (destination != null) {
                destination.addUnits(taken, expiry);
            }
            unitsToTake -= taken;
        }
        remainingUnits -= units;
    }
}
