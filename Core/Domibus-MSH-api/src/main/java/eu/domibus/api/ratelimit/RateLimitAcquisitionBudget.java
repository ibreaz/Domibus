package eu.domibus.api.ratelimit;

import java.util.concurrent.TimeUnit;

/**
 * Tracks the remaining time available to acquire tokens across all rules in one request's evaluation.
 * The caller creates one budget before evaluating the rules and reuses it for every rule and
 * repeated acquisition attempt. For example, with a 1,000 ms budget, a first rule taking 700 ms
 * leaves approximately 300 ms for the remaining rules; entering another rule never restarts the deadline.
 * <p>
 * Acquiring tokens means asking the configured storage to reserve a batch of quota and return a
 * lease. With Hazelcast storage, this involves a Hazelcast operation; with LOCAL storage, it uses
 * the in-memory implementation. Consuming valid tokens already cached locally needs no storage
 * acquisition. If another thread is already acquiring tokens for the same key, a caller waits
 * for that shared operation using its own evaluation's budget instead of submitting another one.
 * <p>
 * All elapsed time since construction counts, including earlier rules and processing between
 * waits. {@link System#nanoTime()} measures elapsed time independently of wall-clock adjustments.
 * When no time remains, the limiter cannot start another acquisition or wait longer, but it can
 * still consume valid local tokens or inspect an already completed acquisition.
 * <p>
 * This budget is an acquisition deadline, not a strict execution-time limit for
 * {@link RateLimiterService#tryConsume(RateLimitKey, RateLimitConfiguration, long, RateLimitAcquisitionBudget)}.
 * It does not schedule an interrupt or cancel a pending storage operation. Lock contention,
 * thread scheduling and processing can delay the method's return beyond the deadline.
 * A caller timing out leaves the shared acquisition running so other callers can use its result.
 */
public final class RateLimitAcquisitionBudget {
    private final long startedNanos = System.nanoTime();
    private final long timeoutNanos;

    /**
     * Starts an acquisition budget for one evaluation.
     *
     * @param timeoutMillis allowed elapsed duration in milliseconds
     * @throws DomibusRateLimitException if the duration is not positive or cannot be represented in nanoseconds
     */
    public RateLimitAcquisitionBudget(long timeoutMillis) {
        if (timeoutMillis <= 0 || timeoutMillis > Long.MAX_VALUE / 1_000_000L) {
            throw new DomibusRateLimitException("Acquisition timeout must be positive and representable in nanoseconds");
        }
        timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
    }

    /**
     * Returns the time left for acquisition waiting without restarting or extending the deadline.
     *
     * @return remaining nanoseconds, or zero once the budget is exhausted
     */
    public long remainingNanos() {
        return Math.max(0L, timeoutNanos - (System.nanoTime() - startedNanos));
    }
}
