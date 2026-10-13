package eu.domibus.core.ratelimit;

import eu.domibus.api.ratelimit.DomibusRateLimitCancellationException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static eu.domibus.core.ratelimit.RateLimiterTestProperties.BLUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two callers for the same key share one storage acquisition: the first submits it, the second joins it
 * while it is pending. These tests fail that shared acquisition and check that the joining caller gets
 * the same outcome as the caller that submitted it, rather than waiting until its budget runs out.
 *
 * @author Ionut Breaz
 */
@Timeout(30)
class RateLimiterSharedAcquisitionFailureIT {

    private final RateLimitKey key = RateLimitKey.global("blue", RateLimitDirection.RECEIVING);
    private final RateLimitConfiguration configuration = RateLimitConfiguration.builder()
            .ruleId("shared").limit(20).windowMillis(60_000).bucketMillis(5_000)
            .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
            .maxLeaseUnits(10).maxLeasePercentage(100).leaseTtlMillis(5_000).build();

    private ControlledStorage storage;
    private final List<Caller> callers = new ArrayList<>();

    @BeforeEach
    void setUp() {
        storage = new ControlledStorage();
    }

    @AfterEach
    void stopCallers() throws InterruptedException {
        for (Caller caller : callers) {
            caller.close();
        }
    }

    @Test
    void joiningCallerReceivesTheSameStorageFailureAsTheSubmitter() throws Exception {
        DefaultRateLimiterService service = service();
        Caller submitter = waitingCaller(() -> service.tryConsume(key, configuration));
        Caller joiner = waitingCaller(() -> service.tryConsume(key, configuration));
        assertEquals(1, storage.acquisitions.get(), "The joiner must not submit its own acquisition");

        DomibusRateLimitStorageException failure = new DomibusRateLimitStorageException("Storage unavailable",
                new IOException("Connection lost"));
        storage.fail(failure);

        assertSame(failure, submitter.failure());
        assertSame(failure, joiner.failure());
    }

    @Test
    void joiningCallerSeesACancelledAcquisitionAsCancellation() throws Exception {
        DefaultRateLimiterService service = service();
        Caller submitter = waitingCaller(() -> service.tryConsume(key, configuration));
        Caller joiner = waitingCaller(() -> service.tryConsume(key, configuration));

        storage.pending.cancel(false);

        assertInstanceOf(DomibusRateLimitCancellationException.class, submitter.failure());
        assertInstanceOf(DomibusRateLimitCancellationException.class, joiner.failure());
    }

    @Test
    void joiningCallerSeesACheckedFailureAsADomibusError() throws Exception {
        DefaultRateLimiterService service = service();
        Caller submitter = waitingCaller(() -> service.tryConsume(key, configuration));
        Caller joiner = waitingCaller(() -> service.tryConsume(key, configuration));
        IOException cause = new IOException("Unexpected backend failure");

        storage.fail(cause);

        for (Throwable failure : List.of(submitter.failure(), joiner.failure())) {
            assertEquals(DomibusRateLimitException.class, failure.getClass());
            assertSame(cause, failure.getCause());
        }
    }

    @Test
    void aFailedAcquisitionIsNotReusedAndTheNextCallerAcquiresAgain() throws Exception {
        DefaultRateLimiterService service = service();
        Caller submitter = waitingCaller(() -> service.tryConsume(key, configuration));
        Caller joiner = waitingCaller(() -> service.tryConsume(key, configuration));
        storage.fail(new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost")));
        submitter.failure();
        joiner.failure();

        storage.recover();
        RateLimitDecision next = service.tryConsume(key, configuration);

        assertEquals(RateLimitOutcome.ACCEPTED, next.getOutcome());
        assertEquals(10L, next.getGrantedUnits());
        assertEquals(2, storage.acquisitions.get());
    }

    @Test
    void underRejectBothCallersOfTheSharedAcquisitionAreRefusedWithTheStorageFailure() throws Exception {
        ConfiguredRateLimiterService service = configuredService("REJECT");
        Caller submitter = waitingCaller(() -> firstDecision(service));
        Caller joiner = waitingCaller(() -> firstDecision(service));
        DomibusRateLimitStorageException failure = new DomibusRateLimitStorageException("Storage unavailable",
                new IOException("Connection lost"));

        storage.fail(failure);

        assertSame(failure, submitter.failure());
        assertSame(failure, joiner.failure());
    }

    @Test
    void underAllowBothCallersOfTheSharedAcquisitionAreAdmittedUnverified() throws Exception {
        ConfiguredRateLimiterService service = configuredService("ALLOW");
        Caller submitter = waitingCaller(() -> firstDecision(service));
        Caller joiner = waitingCaller(() -> firstDecision(service));

        storage.fail(new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost")));

        for (RateLimitDecision decision : List.of(submitter.decision(), joiner.decision())) {
            assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, decision.getOutcome());
            assertEquals("receivingGlobal", decision.getRuleId());
        }
        assertEquals(1, storage.acquisitions.get());
    }

    private DefaultRateLimiterService service() {
        return new DefaultRateLimiterService(storage, Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 5_000L);
    }

    private ConfiguredRateLimiterService configuredService(String storageFailureAction) {
        RateLimiterTestProperties properties = new RateLimiterTestProperties();
        properties.overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, storageFailureAction);
        properties.overrides.setProperty("blue." + DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "5000");
        return properties.configuredService(properties.configurationProvider(), service());
    }

    private static RateLimitDecision firstDecision(ConfiguredRateLimiterService service) {
        return service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1).getDecisions().get(0);
    }

    /** Starts a caller and returns once it is blocked on the pending acquisition. */
    private Caller waitingCaller(Supplier<RateLimitDecision> action) throws InterruptedException {
        Caller caller = new Caller(action);
        callers.add(caller);
        caller.awaitWaiting();
        return caller;
    }

    /** Storage whose acquisitions stay pending until the test fails them, then grants normally once recovered. */
    private static class ControlledStorage implements RateLimiterStorage {
        final AtomicInteger acquisitions = new AtomicInteger();
        final InMemoryRateLimiterStorage delegate = new InMemoryRateLimiterStorage();
        volatile CompletableFuture<RateLimitLeaseResult> pending;
        volatile boolean recovered;

        @Override
        public CompletableFuture<RateLimitLeaseResult> acquireLeaseAsync(String storageKey, RateLimitConfiguration configuration,
                                                                         long requestedUnits, long minimumUnits, long nowMillis) {
            acquisitions.incrementAndGet();
            if (recovered) {
                return delegate.acquireLeaseAsync(storageKey, configuration, requestedUnits, minimumUnits, nowMillis)
                        .toCompletableFuture();
            }
            pending = new CompletableFuture<>();
            return pending;
        }

        void fail(Throwable failure) {
            pending.completeExceptionally(failure);
        }

        void recover() {
            recovered = true;
        }
    }

    private static class Caller implements AutoCloseable {
        final CompletableFuture<RateLimitDecision> result = new CompletableFuture<>();
        final Thread thread;

        Caller(Supplier<RateLimitDecision> action) {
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
            while (thread.getState() != Thread.State.TIMED_WAITING) {
                assertTrue(thread.isAlive() && System.nanoTime() < deadline, "Caller must reach the pending acquisition");
                Thread.sleep(1);
            }
        }

        RateLimitDecision decision() throws Exception {
            return result.get(5, TimeUnit.SECONDS);
        }

        Throwable failure() {
            ExecutionException failure = assertThrows(ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
            return failure.getCause();
        }

        @Override
        public void close() throws InterruptedException {
            thread.interrupt();
            thread.join(5_000);
            assertTrue(!thread.isAlive(), "Caller must finish");
        }
    }
}
