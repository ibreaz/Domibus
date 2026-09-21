package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitDecision;

import java.util.List;

/**
 * Aggregated result after evaluating all matching configured rate limiter rules.
 */
public class RateLimiterEvaluationResult {

    protected final boolean accepted;
    protected final List<RateLimitDecision> decisions;
    protected final RateLimitDecision rejectedDecision;

    protected RateLimiterEvaluationResult(boolean accepted, List<RateLimitDecision> decisions, RateLimitDecision rejectedDecision) {
        this.accepted = accepted;
        this.decisions = List.copyOf(decisions);
        this.rejectedDecision = rejectedDecision;
    }

    public static RateLimiterEvaluationResult accepted(List<RateLimitDecision> decisions) {
        return new RateLimiterEvaluationResult(true, decisions, null);
    }

    public static RateLimiterEvaluationResult rejected(List<RateLimitDecision> decisions, RateLimitDecision rejectedDecision) {
        return new RateLimiterEvaluationResult(false, decisions, rejectedDecision);
    }

    public boolean isAccepted() {
        return accepted;
    }

    public List<RateLimitDecision> getDecisions() {
        return decisions;
    }

    public RateLimitDecision getRejectedDecision() {
        return rejectedDecision;
    }
}
