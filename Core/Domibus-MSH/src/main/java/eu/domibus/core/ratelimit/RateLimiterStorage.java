package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;

import java.util.concurrent.CompletionStage;

/**
 * Storage abstraction used by the core rate limiter.
 * */
public interface RateLimiterStorage {

    /**
     * Starts an atomic reservation, without applying a domain's storage-failure action.
     * A backend failure does not provide a lease or establish quota exhaustion. Its reservation
     * may still have been recorded remotely and must not be refunded or retried here.
     * The node's per-key coordinator owns completion; a caller stopping its wait must not cancel
     * this operation. Local storage may return an already completed stage without a worker task.
     *
     * A recognized storage-availability failure is reported with {@link DomibusRateLimitStorageException},
     * either during submission or through exceptional completion, preserving its cause. Validation,
     * configuration, execution, cancellation and interruption errors remain outside this boundary.
     */
    CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(String storageKey,
                                                          RateLimitConfiguration configuration,
                                                          long requestedUnits,
                                                          long minimumUnits,
                                                          long nowMillis);
}
