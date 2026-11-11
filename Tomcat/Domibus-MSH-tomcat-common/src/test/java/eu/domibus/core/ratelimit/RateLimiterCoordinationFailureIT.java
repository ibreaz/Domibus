package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks what happens when the shared storage fails while several callers wait for the same storage request.
 * When callers need units for the same rule at the same time, only the first one asks the storage and the others
 * wait for its answer. The test decides when, and how, the storage answers.
 * Only the last test reads its configuration from Domibus properties; the others pass a rule configuration directly.
 *
 * @author Ionut Breaz
 */
@Timeout(30)
class RateLimiterCoordinationFailureIT extends AbstractRateLimiterIT {

    private final RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
    private final RateLimitConfiguration configuration = RateLimitConfiguration.builder()
            .ruleId("coordination-failure").limit(20).windowMillis(60_000).bucketMillis(5_000)
            .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
            .leaseBatchUnits(10).maxLeasePercentage(100).build();

    /**
     * Two callers need units at the same time: the first asks the storage, the second waits for that same request
     * instead of sending its own. When the storage fails, both callers get the same storage exception.
     */
    @Test
    void joiningCallerReceivesTheSameStorageFailureAsTheSubmitter() throws Exception {
        ControlledStorage storage = new ControlledStorage();
        RateLimiterService service = service(storage);
        DomibusRateLimitStorageException backendFailure = new DomibusRateLimitStorageException("Storage unavailable",
                new IOException("Connection lost"));
        Attempt first = new Attempt(() -> service.tryConsume(key, configuration));
        Attempt second = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            first.awaitWaiting();
            second.awaitWaiting();
            assertEquals(1, storage.acquireCount, "The second caller must join the pending acquisition");

            storage.fail(backendFailure);

            for (Attempt attempt : List.of(first, second)) {
                ExecutionException failure = assertThrows(ExecutionException.class,
                        () -> attempt.result.get(5, TimeUnit.SECONDS));
                assertSame(backendFailure, failure.getCause());
            }
        } finally {
            first.close();
            second.close();
        }
    }

    /**
     * Same setup, but the storage fails with a checked exception (IOException):
     * both callers get it wrapped in a DomibusRateLimitException.
     */
    @Test
    void joiningCallerReceivesACheckedBackendFailureAsDomibusError() throws Exception {
        ControlledStorage storage = new ControlledStorage();
        RateLimiterService service = service(storage);
        IOException backendFailure = new IOException("Unexpected backend failure");
        Attempt first = new Attempt(() -> service.tryConsume(key, configuration));
        Attempt second = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            first.awaitWaiting();
            second.awaitWaiting();

            storage.fail(backendFailure);

            for (Attempt attempt : List.of(first, second)) {
                ExecutionException failure = assertThrows(ExecutionException.class,
                        () -> attempt.result.get(5, TimeUnit.SECONDS));
                assertEquals(DomibusRateLimitException.class, failure.getCause().getClass());
                assertSame(backendFailure, failure.getCause().getCause());
            }
        } finally {
            first.close();
            second.close();
        }
    }

    /**
     * A failed shared storage request isn't left pending: once the storage recovers,
     * the next caller sends a new request (the second storage call) and gets its units.
     */
    @Test
    void failedSharedAcquisitionIsReleasedSoTheNextCallerAcquiresAgain() throws Exception {
        ControlledStorage storage = new ControlledStorage();
        RateLimiterService service = service(storage);
        Attempt first = new Attempt(() -> service.tryConsume(key, configuration));
        Attempt second = new Attempt(() -> service.tryConsume(key, configuration));
        try {
            first.awaitWaiting();
            second.awaitWaiting();
            storage.fail(new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost")));
            assertThrows(ExecutionException.class, () -> first.result.get(5, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> second.result.get(5, TimeUnit.SECONDS));

            storage.recover();
            RateLimitDecision next = service.tryConsume(key, configuration);

            assertEquals(RateLimitOutcome.ACCEPTED, next.getOutcome());
            assertEquals(10L, next.getGrantedUnits());
            assertEquals(2, storage.acquireCount);
        } finally {
            first.close();
            second.close();
        }
    }

    /**
     * A six-unit request holds four local units while acquiring the missing two. If storage fails,
     * a later request can spend those four exactly once while storage is still unavailable.
     */
    @Test
    void failedPartialRefillReleasesHeldUnitsForOneLaterDebit() {
        InMemoryRateLimiterStorage availableStorage = new InMemoryRateLimiterStorage();
        AtomicBoolean storageAvailable = new AtomicBoolean(true);
        DomibusRateLimitStorageException backendFailure = new DomibusRateLimitStorageException("Storage unavailable",
                new IOException("Connection lost"));
        RateLimiterStorage storage = (storageKey, rule, requested, minimum, now) -> {
            if (storageAvailable.get()) {
                return availableStorage.acquireLeaseAsync(storageKey, rule, requested, minimum, now);
            }
            return CompletableFuture.failedFuture(backendFailure);
        };
        RateLimiterService service = service(storage);

        RateLimitDecision initial = service.tryConsume(key, configuration, 6);
        assertEquals(4L, initial.getRemainingLocalUnits());
        storageAvailable.set(false);
        DomibusRateLimitStorageException failedRefill = assertThrows(DomibusRateLimitStorageException.class,
                () -> service.tryConsume(key, configuration, 6));
        assertSame(backendFailure, failedRefill);

        RateLimitDecision remainingFour = service.tryConsume(key, configuration, 4);
        assertEquals(RateLimitOutcome.ACCEPTED, remainingFour.getOutcome());
        assertEquals(0L, remainingFour.getGrantedUnits());
        assertEquals(0L, remainingFour.getRemainingLocalUnits());
        assertThrows(DomibusRateLimitStorageException.class, () -> service.tryConsume(key, configuration));
    }

    /**
     * With the storage failure action ALLOW, a failure of the shared storage request lets both waiting callers
     * through as ALLOWED_UNVERIFIED, with a single storage call.
     */
    @Test
    void sharedStorageFailureAdmitsBothCallersUnverifiedUnderAllow() throws Exception {
        changeProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        changeProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "5000");
        ControlledStorage storage = new ControlledStorage();
        ConfiguredRateLimiterService service = configuredService(service(storage));
        // Loaded here, so the callers don't wait on property reads, which awaitWaiting would mistake for the reply.
        rateLimiterConfigurationProvider.getConfiguration(DEFAULT_DOMAIN);
        Attempt first = new Attempt(() -> service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0));
        Attempt second = new Attempt(() -> service.tryConsume(DEFAULT_DOMAIN, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0));
        try {
            first.awaitWaiting();
            second.awaitWaiting();
            assertEquals(1, storage.acquireCount, "The second caller must join the pending acquisition");

            storage.fail(new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost")));

            for (Attempt attempt : List.of(first, second)) {
                RateLimitDecision decision = attempt.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, decision.getOutcome());
                assertEquals("receivingGlobal", decision.getRuleId());
            }
            assertEquals(1, storage.acquireCount, "The failure must not be retried");
        } finally {
            first.close();
            second.close();
        }
    }

    private RateLimiterService service(RateLimiterStorage storage) {
        return new DefaultRateLimiterService(storage, FIXED_CLOCK, 5_000L);
    }

    private static class ControlledStorage implements RateLimiterStorage {
        final InMemoryRateLimiterStorage available = new InMemoryRateLimiterStorage();
        final List<CompletableFuture<RateLimitLeaseResult>> replies = new ArrayList<>();
        volatile int acquireCount;
        boolean recovered;

        @Override
        public synchronized CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(String storageKey,
                RateLimitConfiguration configuration, long requestedUnits, long minimumUnits, long nowMillis) {
            acquireCount++;
            if (recovered) {
                return available.acquireLeaseAsync(storageKey, configuration, requestedUnits, minimumUnits, nowMillis);
            }
            CompletableFuture<RateLimitLeaseResult> reply = new CompletableFuture<>();
            replies.add(reply);
            return reply;
        }

        void fail(Throwable failure) {
            pendingReplies().forEach(reply -> reply.completeExceptionally(failure));
        }

        synchronized void recover() {
            recovered = true;
        }

        private synchronized List<CompletableFuture<RateLimitLeaseResult>> pendingReplies() {
            List<CompletableFuture<RateLimitLeaseResult>> pending = new ArrayList<>(replies);
            replies.clear();
            return pending;
        }
    }

    private static class Attempt implements AutoCloseable {
        final CompletableFuture<RateLimitDecision> result = new CompletableFuture<>();
        final Thread thread;

        Attempt(java.util.function.Supplier<RateLimitDecision> action) {
            thread = new Thread(() -> {
                try {
                    result.complete(action.get());
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
            thread.start();
        }

        void awaitWaiting() throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (thread.getState() != Thread.State.WAITING && thread.getState() != Thread.State.TIMED_WAITING) {
                assertTrue(thread.isAlive() && System.nanoTime() < deadline, "Caller must reach its pending reply");
                Thread.sleep(1);
            }
        }

        @Override
        public void close() throws InterruptedException {
            thread.interrupt();
            thread.join(5_000);
            assertTrue(!thread.isAlive(), "Caller must finish");
        }
    }
}
