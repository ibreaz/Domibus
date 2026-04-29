package eu.domibus.core.ratelimit;

import java.io.Serializable;

/**
 * Result returned by the storage layer when a node asks for a local lease.
 * */
public class RateLimitLeaseResult implements Serializable {

    private static final long serialVersionUID = 1L;

    protected final long grantedUnits;
    protected final long remainingClusterUnits;
    protected final long expiresAtMillis;
    protected final long retryAfterMillis;

    public RateLimitLeaseResult(long grantedUnits, long remainingClusterUnits, long expiresAtMillis, long retryAfterMillis) {
        this.grantedUnits = grantedUnits;
        this.remainingClusterUnits = remainingClusterUnits;
        this.expiresAtMillis = expiresAtMillis;
        this.retryAfterMillis = retryAfterMillis;
    }

    public static RateLimitLeaseResult granted(long grantedUnits, long remainingClusterUnits, long expiresAtMillis) {
        return new RateLimitLeaseResult(grantedUnits, remainingClusterUnits, expiresAtMillis, 0L);
    }

    public static RateLimitLeaseResult rejected(long retryAfterMillis) {
        return new RateLimitLeaseResult(0L, 0L, 0L, retryAfterMillis);
    }

    public boolean isGranted() {
        return grantedUnits > 0;
    }

    public long getGrantedUnits() {
        return grantedUnits;
    }

    public long getRemainingClusterUnits() {
        return remainingClusterUnits;
    }

    public long getExpiresAtMillis() {
        return expiresAtMillis;
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
