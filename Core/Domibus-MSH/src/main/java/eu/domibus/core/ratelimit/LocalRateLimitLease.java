package eu.domibus.core.ratelimit;

/**
 * Local lease consumed without contacting shared storage.
 * */
public class LocalRateLimitLease {

    protected long remainingUnits;
    protected final long expiresAtMillis;

    public LocalRateLimitLease(long remainingUnits, long expiresAtMillis) {
        this.remainingUnits = remainingUnits;
        this.expiresAtMillis = expiresAtMillis;
    }

    public synchronized boolean tryConsume(long requestCost, long nowMillis) {
        if (requestCost <= 0 || remainingUnits < requestCost || expiresAtMillis <= nowMillis) {
            return false;
        }
        remainingUnits -= requestCost;
        return true;
    }

    public synchronized long getRemainingUnits() {
        return remainingUnits;
    }

    public long getExpiresAtMillis() {
        return expiresAtMillis;
    }
}
