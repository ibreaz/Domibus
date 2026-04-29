package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;

/**
 * Shared lease acquisition logic used by local and Hazelcast storage implementations.
 * */
public class AcquireRateLimitLeaseCommand {

    protected final RateLimitConfiguration configuration;
    protected final long requestedUnits;
    protected final long minimumUnits;
    protected final long nowMillis;

    public AcquireRateLimitLeaseCommand(RateLimitConfiguration configuration, long requestedUnits, long minimumUnits, long nowMillis) {
        this.configuration = configuration;
        this.requestedUnits = requestedUnits;
        this.minimumUnits = minimumUnits;
        this.nowMillis = nowMillis;
    }

    public LeaseUpdate execute(RateLimiterClusterState currentState) {
        RateLimiterClusterState state = currentState;
        if (state == null || !state.matches(configuration)) {
            state = RateLimiterClusterState.create(configuration, nowMillis);
        }

        final long reservedInWindow = state.getReservedUnitsInWindow(nowMillis);
        final long available = configuration.getLimit() - reservedInWindow;
        if (available < minimumUnits) {
            return new LeaseUpdate(state, RateLimitLeaseResult.rejected(state.calculateRetryAfterMillis(nowMillis)));
        }

        final long grantedUnits = Math.min(requestedUnits, available);
        state.reserve(nowMillis, grantedUnits);
        final long remainingClusterUnits = available - grantedUnits;
        return new LeaseUpdate(state, RateLimitLeaseResult.granted(grantedUnits, remainingClusterUnits, configuration.calculateLeaseExpiryMillis(nowMillis)));
    }

    public static class LeaseUpdate {

        protected final RateLimiterClusterState state;
        protected final RateLimitLeaseResult result;

        public LeaseUpdate(RateLimiterClusterState state, RateLimitLeaseResult result) {
            this.state = state;
            this.result = result;
        }

        public RateLimiterClusterState getState() {
            return state;
        }

        public RateLimitLeaseResult getResult() {
            return result;
        }
    }
}
