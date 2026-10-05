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

    /**
     * Checks available quota and reserves capacity for a new local lease.
     * <p>
     * {@code requestedUnits} is the preferred batch, while {@code minimumUnits} is the smallest
     * useful grant for the current request. The caller must supply positive values with
     * {@code minimumUnits <= requestedUnits} and {@code minimumUnits <= configuration.getLimit()}.
     * A smaller-than-requested grant is allowed as long as it meets that minimum. For example,
     * with 12 units available, a preferred batch of 20 and a minimum of 5, all 12 units are reserved.
     * <p>
     * The caller must execute this read/check/reserve sequence atomically for the storage key:
     * local storage uses a map compute operation and Hazelcast uses an entry processor. This method
     * does not provide synchronization itself. It mutates compatible existing state in place and
     * returns the state to persist together with the grant or rejection result.
     * <p>
     * All granted units are reserved immediately, including units that will be consumed locally
     * later. Unused units are not refunded when a lease expires; their reservations age out of the
     * lease-aware accounting horizon. Rejection adds no reservation and estimates a retry delay
     * for the minimum useful grant, not for the preferred batch.
     * <p>
     * State accounting never moves behind its latest reservation timestamp, even when callers'
     * timestamps arrive out of order. Retry delay remains relative to this command's timestamp,
     * and a granted lease retains its original timestamp-based expiry without extension.
     *
     * @param currentState state for this storage key, or {@code null} when no entry exists
     * @return the state to persist and the acquisition result, with the original lease expiry
     */
    public LeaseUpdate execute(RateLimiterClusterState currentState) {
        RateLimiterClusterState state = currentState;
        // Start fresh only when state is absent or structurally incompatible, not for a limit change.
        if (state == null || !state.matches(configuration)) {
            state = RateLimiterClusterState.create(configuration, nowMillis);
        }

        final long reservedInWindow = state.getReservedUnitsInWindow(nowMillis);
        // A reduced limit can leave existing reservations above the allowance, making this negative.
        final long available = configuration.getLimit() - reservedInWindow;
        if (available < minimumUnits) {
            // Leave quota unchanged; wait until enough cumulative reservations expire for the request.
            return new LeaseUpdate(state, RateLimitLeaseResult.rejected(
                    state.calculateRetryAfterMillis(nowMillis, configuration.getLimit(), minimumUnits)));
        }

        // A partial batch is useful if it still covers minimumUnits, as checked above.
        final long grantedUnits = Math.min(requestedUnits, available);
        // Charge the complete lease now so other acquisitions cannot reuse its capacity.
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
