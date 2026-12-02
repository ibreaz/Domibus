package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.client.HazelcastClientNotActiveException;
import com.hazelcast.client.HazelcastClientOfflineException;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.HazelcastInstanceNotActiveException;
import com.hazelcast.core.OperationTimeoutException;
import com.hazelcast.map.IMap;
import com.hazelcast.spi.exception.TargetDisconnectedException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.core.ratelimit.RateLimitLeaseResult;
import eu.domibus.core.ratelimit.RateLimiterClusterState;
import eu.domibus.core.ratelimit.RateLimiterStorage;

import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedChannelException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeoutException;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Hazelcast-backed storage using token leasing.
 * Only inactive/offline instances, disconnected targets and backend operation timeouts are
 * classified as storage-availability failures. Generic Hazelcast, execution and serialization
 * wrappers remain errors; they are not searched for an availability cause.
 *
 * <p>Uses native asynchronous submission; no worker waits in a blocking Hazelcast call.
 * Hazelcast's own operation timeout is separate from the limiter's per-request acquisition
 * wait budget. This adapter adds no retry, cancellation or timeout mechanism.</p>
 */
public class HazelcastRateLimiterStorage implements RateLimiterStorage {

    protected final IMap<String, RateLimiterClusterState> map;
    protected final RateLimiterHazelcastMapConfiguration mapConfiguration;

    /**
     * Opens storage only after the production factory has verified its map policy.
     * Retention is also checked for each acquisition, including rules supplied directly through
     * RateLimiterService or changed after this storage instance was created.
     */
    public HazelcastRateLimiterStorage(HazelcastInstance hazelcastInstance,
                                      RateLimiterHazelcastMapConfiguration mapConfiguration) {
        this.mapConfiguration = requireNotNull(mapConfiguration, "mapConfiguration");
        this.map = openMap(hazelcastInstance, mapConfiguration);
    }

    /**
     * Opening registers the map's configuration across the cluster, so it can meet the same availability failures
     * as an acquisition. They are classified the same way: a recognized one becomes a storage failure.
     */
    private IMap<String, RateLimiterClusterState> openMap(HazelcastInstance hazelcastInstance,
                                                          RateLimiterHazelcastMapConfiguration mapConfiguration) {
        try {
            return new RateLimiterHazelcastMapFactory(hazelcastInstance).createRateLimiterMap(mapConfiguration);
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            // classifyFailure returns either the storage failure or this same exception, both unchecked.
            throw (RuntimeException) classifyFailure("map " + mapConfiguration.getMapName(), e);
        }
    }

    @Override
    public CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(String storageKey,
                                                                  RateLimitConfiguration configuration,
                                                                  long requestedUnits,
                                                                  long minimumUnits,
                                                                  long nowMillis) {
        // Local arithmetic only; no extra distributed lookup or write is needed for this validation.
        mapConfiguration.validateRetention(configuration);
        try {
            CompletionStage<RateLimitLeaseResult> acquisition = map.submitToKey(storageKey,
                    new AcquireRateLimitLeaseEntryProcessor(configuration, requestedUnits, minimumUnits, nowMillis));
            CompletableFuture<RateLimitLeaseResult> completion = new CompletableFuture<>();
            acquisition.whenComplete((lease, failure) -> {
                if (failure == null) {
                    completion.complete(lease);
                } else {
                    // Do not use the completion thread's interrupt state as the requesting
                    // thread's cancellation signal, or peel arbitrary backend wrappers.
                    completion.completeExceptionally(classifyFailure(storageKey, failure));
                }
            });
            return completion;
        } catch (HazelcastInstanceNotActiveException | HazelcastClientNotActiveException
                 | HazelcastClientOfflineException | TargetDisconnectedException | OperationTimeoutException e) {
            if (Thread.currentThread().isInterrupted() || !hasOnlyAvailabilityCauses(e)) {
                throw e;
            }
            throw storageUnavailable(storageKey, e);
        }
    }

    private Throwable classifyFailure(String storageKey, Throwable failure) {
        if ((failure instanceof HazelcastInstanceNotActiveException
                || failure instanceof HazelcastClientNotActiveException
                || failure instanceof HazelcastClientOfflineException
                || failure instanceof TargetDisconnectedException
                || failure instanceof OperationTimeoutException)
                && hasOnlyAvailabilityCauses(failure)) {
            return storageUnavailable(storageKey, failure);
        }
        return failure;
    }

    private DomibusRateLimitStorageException storageUnavailable(String storageKey, Throwable failure) {
        return new DomibusRateLimitStorageException("Hazelcast rate limiter storage is unavailable for [" + storageKey + "]", failure);
    }

    private boolean hasOnlyAvailabilityCauses(Throwable failure) {
        // A recognized top-level exception still must not hide cancellation, interruption,
        // validation, serialization or a remote implementation error in its causal chain.
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (!seen.add(cause) || !isAvailabilityCause(cause)) {
                return false;
            }
        }
        return true;
    }

    private boolean isAvailabilityCause(Throwable cause) {
        return cause instanceof HazelcastInstanceNotActiveException
                || cause instanceof HazelcastClientNotActiveException
                || cause instanceof HazelcastClientOfflineException
                || cause instanceof TargetDisconnectedException
                || cause instanceof OperationTimeoutException
                || cause instanceof SocketException
                || cause instanceof SocketTimeoutException
                || cause instanceof EOFException
                || cause instanceof TimeoutException
                || (cause instanceof ClosedChannelException && !(cause instanceof ClosedByInterruptException));
    }
}
