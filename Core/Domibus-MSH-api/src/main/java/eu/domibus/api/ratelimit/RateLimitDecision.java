package eu.domibus.api.ratelimit;

import java.io.Serializable;

/**
 * Result of a rate limiter consume attempt.
 * */
public class RateLimitDecision implements Serializable {

    private static final long serialVersionUID = 1L;

    protected final boolean accepted;
    protected final String storageKey;
    protected final String ruleId;
    protected final long grantedUnits;
    protected final long remainingLocalUnits;
    protected final long retryAfterMillis;

    protected RateLimitDecision(boolean accepted, String storageKey, String ruleId, long grantedUnits, long remainingLocalUnits, long retryAfterMillis) {
        this.accepted = accepted;
        this.storageKey = storageKey;
        this.ruleId = ruleId;
        this.grantedUnits = grantedUnits;
        this.remainingLocalUnits = remainingLocalUnits;
        this.retryAfterMillis = retryAfterMillis;
    }

    public static RateLimitDecision accepted(String storageKey, String ruleId, long grantedUnits, long remainingLocalUnits) {
        return new RateLimitDecision(true, storageKey, ruleId, grantedUnits, remainingLocalUnits, 0L);
    }

    public static RateLimitDecision rejected(String storageKey, String ruleId, long retryAfterMillis) {
        return new RateLimitDecision(false, storageKey, ruleId, 0L, 0L, retryAfterMillis);
    }

    public boolean isAccepted() {
        return accepted;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getRuleId() {
        return ruleId;
    }

    public long getGrantedUnits() {
        return grantedUnits;
    }

    public long getRemainingLocalUnits() {
        return remainingLocalUnits;
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
