package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.multitenancy.DomainContextProviderImpl;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManagerImpl;
import eu.domibus.core.property.NestedPropertiesManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.PropertyRetrieveManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mapstruct.factory.Mappers;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks what happens when the shared storage fails while several callers wait for the same storage request.
 * When callers need units for the same rule at the same time, only the first one asks the storage and the others
 * wait for its answer. The test decides when, and how, the storage answers.
 *
 * @author Ionut Breaz
 */
@Timeout(30)
class RateLimiterCoordinationFailureIT {

    private static final Domain BLUE = new Domain("blue", "Blue");

    private final RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
    private final RateLimitConfiguration configuration = RateLimitConfiguration.builder()
            .ruleId("coordination-failure").limit(20).windowMillis(60_000).bucketMillis(5_000)
            .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
            .maxLeaseUnits(10).maxLeasePercentage(100).leaseTtlMillis(5_000).build();

    private Properties defaults;
    private Properties overrides;
    private DomibusPropertyProvider propertyProvider;

    @BeforeEach
    void setUp() throws IOException {
        defaults = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/config/domibus-default.properties")) {
            assertNotNull(input);
            defaults.load(input);
        }
        overrides = new Properties();
        overrides.setProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA, "general");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");
        configurePropertyProvider();
    }

    private void configurePropertyProvider() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new PropertiesPropertySource("test-overrides", overrides));
        environment.getPropertySources().addLast(new PropertiesPropertySource("domibus-defaults", defaults));

        PropertyProviderHelper helper = new PropertyProviderHelper(environment);
        NestedPropertiesManager nestedProperties = new NestedPropertiesManager(environment, helper);
        GlobalPropertyMetadataManagerImpl metadata = new GlobalPropertyMetadataManagerImpl(
                List.of(new CorePropertyMetadataManagerImpl()), List.of(), nestedProperties,
                Mappers.getMapper(DomibusPropertyMetadataMapper.class));
        PropertyRetrieveManager retrieval = new PropertyRetrieveManager(environment, metadata, helper, null, null);
        PropertyProviderDispatcher dispatcher = new PropertyProviderDispatcher(metadata, retrieval, null, null, helper);
        // Only unencrypted property reads are exercised; mutation, vault, and application lifecycle are not wired.
        propertyProvider = new DomibusPropertyProviderImpl(metadata, dispatcher,
                new PrimitivePropertyTypesManager(defaults), nestedProperties, environment, helper,
                null, null, null, null, null);
    }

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
     * With the storage failure action ALLOW, a failure of the shared storage request lets both waiting callers
     * through as ALLOWED_UNVERIFIED, with a single storage call.
     */
    @Test
    void sharedStorageFailureAdmitsBothCallersUnverifiedUnderAllow() throws Exception {
        overrides.setProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, "ALLOW");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "5000");
        ControlledStorage storage = new ControlledStorage();
        ConfiguredRateLimiterService service = configuredService(storage);
        Attempt first = new Attempt(() -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0));
        Attempt second = new Attempt(() -> service.tryConsume(BLUE, RateLimitDirection.RECEIVING, Map.of(), 1)
                .getDecisions().get(0));
        try {
            first.awaitWaiting();
            second.awaitWaiting();

            storage.fail(new DomibusRateLimitStorageException("Storage unavailable", new IOException("Connection lost")));

            for (Attempt attempt : List.of(first, second)) {
                RateLimitDecision decision = attempt.result.get(5, TimeUnit.SECONDS);
                assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, decision.getOutcome());
                assertEquals("receivingGlobal", decision.getRuleId());
            }
            assertEquals(1, storage.acquireCount);
        } finally {
            first.close();
            second.close();
        }
    }

    private RateLimiterService service(RateLimiterStorage storage) {
        return new DefaultRateLimiterService(storage,
                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), 5_000L);
    }

    private ConfiguredRateLimiterService configuredService(RateLimiterStorage storage) {
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        ReflectionTestUtils.setField(context, "domibusPropertyProvider", propertyProvider);
        RateLimiterConfigurationProviderImpl provider = new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), context);
        return new ConfiguredRateLimiterService(provider,
                new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL, service(storage))), context);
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
