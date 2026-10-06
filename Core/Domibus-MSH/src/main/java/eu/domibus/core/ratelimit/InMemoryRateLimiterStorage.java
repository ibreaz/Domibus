package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.RateLimitConfiguration;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JVM-local implementation of {@link RateLimiterStorage}.
 * <p>
 * This storage is intended for unit tests, local development, and local-only rate limiting. It can
 * also be used in a clustered Domibus deployment when each node must enforce its own independent
 * per-node limit. Use Hazelcast-backed storage when all nodes must reserve from the same shared
 * cluster-wide state.
 * <p>
 * The implementation uses {@link ConcurrentMap#compute(Object, java.util.function.BiFunction)} to
 * mirror Hazelcast's single-key atomic entry processor behavior. For a given storage key, the
 * current {@link RateLimiterClusterState} is read, the lease acquisition command is executed, and the
 * updated state is written back as one atomic map operation.
 * <p>
 * The {@link AtomicReference} used in {@link #acquireLeaseAsync(String, RateLimitConfiguration, long, long, long)}
 * is only a mutable holder for the lease result produced inside the compute lambda. The map compute
 * function itself can return only the new map value, which is the updated cluster state.
 */
public class InMemoryRateLimiterStorage implements RateLimiterStorage {

    protected final ConcurrentMap<String, RateLimiterClusterState> states = new ConcurrentHashMap<>();

    @Override
    public CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(String storageKey,
                                                                  RateLimitConfiguration configuration,
                                                                  long requestedUnits,
                                                                  long minimumUnits,
                                                                  long nowMillis) {
        final AtomicReference<RateLimitLeaseResult> result = new AtomicReference<>();
        states.compute(storageKey, (key, currentState) -> {
            final AcquireRateLimitLeaseCommand.LeaseUpdate update = new AcquireRateLimitLeaseCommand(configuration, requestedUnits, minimumUnits, nowMillis).execute(currentState);
            result.set(update.getResult());
            return update.getState();
        });
        return CompletableFuture.completedFuture(result.get());
    }
}
