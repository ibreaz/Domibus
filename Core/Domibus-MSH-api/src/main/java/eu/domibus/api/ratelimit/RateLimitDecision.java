package eu.domibus.api.ratelimit;

import java.io.Serializable;

/**
 * Result of a rate limiter consume attempt for one resolved rule.
 * A retry estimate is present only for temporary quota exhaustion.
 */
public class RateLimitDecision implements Serializable {

    private static final long serialVersionUID = 2L;

    protected final RateLimitOutcome outcome;
    protected final String storageKey;
    protected final String ruleId;
    protected final long grantedUnits;
    protected final long remainingLocalUnits;
    protected final Long retryAfterMillis;
    protected final Long requestCost;
    protected final Long limit;

    protected RateLimitDecision(RateLimitOutcome outcome, String storageKey, String ruleId, long grantedUnits, long remainingLocalUnits,
                                Long retryAfterMillis, Long requestCost, Long limit) {
        this.outcome = outcome;
        this.storageKey = storageKey;
        this.ruleId = ruleId;
        this.grantedUnits = grantedUnits;
        this.remainingLocalUnits = remainingLocalUnits;
        this.retryAfterMillis = retryAfterMillis;
        this.requestCost = requestCost;
        this.limit = limit;
    }

    public static RateLimitDecision accepted(String storageKey, String ruleId, long grantedUnits, long remainingLocalUnits) {
        return new RateLimitDecision(RateLimitOutcome.ACCEPTED, storageKey, ruleId, grantedUnits, remainingLocalUnits, null, null, null);
    }

    public static RateLimitDecision quotaExhausted(String storageKey, String ruleId, long retryAfterMillis) {
        return new RateLimitDecision(RateLimitOutcome.QUOTA_EXHAUSTED, storageKey, ruleId, 0L, 0L, retryAfterMillis, null, null);
    }

    /**
     * An oversized request is not retryable under unchanged cost and allowance.
     * This does not imply that the underlying message is permanently invalid.
     */
    public static RateLimitDecision costExceedsLimit(String storageKey, String ruleId, long requestCost, long limit) {
        return new RateLimitDecision(RateLimitOutcome.COST_EXCEEDS_LIMIT, storageKey, ruleId, 0L, 0L, null, requestCost, limit);
    }

    public boolean isAccepted() {
        return outcome == RateLimitOutcome.ACCEPTED;
    }

    public RateLimitOutcome getOutcome() {
        return outcome;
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

    /**
     * @return the estimated delay for quota exhaustion, or {@code null} when retry does not apply
     */
    public Long getRetryAfterMillis() {
        return retryAfterMillis;
    }

    /**
     * @return the full cost of an oversized request, or {@code null} for other outcomes
     */
    public Long getRequestCost() {
        return requestCost;
    }

    /**
     * @return the allowance exceeded by an oversized request, or {@code null} for other outcomes
     */
    public Long getLimit() {
        return limit;
    }
}
