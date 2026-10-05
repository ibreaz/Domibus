package eu.domibus.core.ratelimit;

import com.hazelcast.client.HazelcastClientNotActiveException;
import com.hazelcast.client.HazelcastClientOfflineException;
import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastException;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.HazelcastInstanceNotActiveException;
import com.hazelcast.core.OperationTimeoutException;
import com.hazelcast.core.RuntimeInterruptedException;
import com.hazelcast.map.IMap;
import com.hazelcast.nio.serialization.HazelcastSerializationException;
import com.hazelcast.spi.exception.TargetDisconnectedException;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.ratelimit.hazelcast.HazelcastRateLimiterStorage;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedChannelException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Failure classification observed through the public core API and the production Hazelcast adapter.
 */
@Timeout(60)
class RateLimiterStorageFailureIT {

    private final RateLimitKey key = RateLimitKey.global("default", RateLimitDirection.RECEIVING);
    private final RateLimitConfiguration configuration = RateLimitConfiguration.builder()
            .ruleId("storage-failure").limit(5).windowMillis(60_000).bucketMillis(5_000)
            .maxBuckets(100).costType(RateLimitCostType.REQUEST_COUNT)
            .maxLeaseUnits(2).maxLeasePercentage(100).leaseTtlMillis(5_000).build();

    @Test
    void memberShutdownPreservesLocalTokensAndClassifiesFailureWhenTheyRunOut() {
        HazelcastInstance member = Hazelcast.newHazelcastInstance(memberConfiguration());
        try {
            RateLimiterService service = service(member);
            assertEquals(RateLimitOutcome.ACCEPTED, service.tryConsume(key, configuration).getOutcome());

            member.shutdown();

            assertEquals(RateLimitOutcome.ACCEPTED, service.tryConsume(key, configuration).getOutcome());
            DomibusRateLimitStorageException failure = assertThrows(DomibusRateLimitStorageException.class,
                    () -> service.tryConsume(key, configuration));
            assertInstanceOf(HazelcastInstanceNotActiveException.class, failure.getCause());
        } finally {
            member.shutdown();
        }
    }

    @ParameterizedTest
    @MethodSource("knownStorageFailures")
    void knownStorageFailuresRetainTheirOriginalBackendCause(RuntimeException backendFailure) {
        RateLimiterService service = failingService(backendFailure);

        DomibusRateLimitStorageException failure = assertThrows(DomibusRateLimitStorageException.class,
                () -> service.tryConsume(key, configuration));

        assertSame(backendFailure, failure.getCause());
    }

    private static Stream<RuntimeException> knownStorageFailures() {
        return Stream.of(
                new HazelcastInstanceNotActiveException(),
                new HazelcastClientNotActiveException(),
                new HazelcastClientOfflineException(),
                new TargetDisconnectedException("target disconnected", new SocketException("connection reset")),
                new TargetDisconnectedException("target timed out", new SocketTimeoutException("read timed out")),
                new TargetDisconnectedException("target closed", new EOFException("end of stream")),
                new TargetDisconnectedException("channel closed", new ClosedChannelException()),
                new OperationTimeoutException("backend operation timed out"),
                new OperationTimeoutException("backend operation timed out", new TimeoutException("no response")),
                new OperationTimeoutException("backend operation timed out",
                        new TargetDisconnectedException("target disconnected", new SocketException("connection reset"))));
    }

    @ParameterizedTest
    @MethodSource("unclassifiedFailures")
    void unexpectedFailuresAndTheirWrappersPropagateUnchanged(Throwable backendFailure) {
        RateLimiterService service = failingService(backendFailure);

        assertSame(backendFailure, assertThrows(Throwable.class, () -> service.tryConsume(key, configuration)));
    }

    @Test
    void interruptedRequestDoesNotTranslateAvailabilityFailureOrClearItsInterruptFlag() {
        HazelcastInstanceNotActiveException backendFailure = new HazelcastInstanceNotActiveException();
        RateLimiterService service = failingService(backendFailure);

        Thread.currentThread().interrupt();
        try {
            assertSame(backendFailure,
                    assertThrows(HazelcastInstanceNotActiveException.class, () -> service.tryConsume(key, configuration)));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private static Stream<Throwable> unclassifiedFailures() {
        OperationTimeoutException cyclicFailure = new OperationTimeoutException("cyclic backend failure");
        cyclicFailure.initCause(new TargetDisconnectedException("cyclic disconnect", cyclicFailure));
        return Stream.of(
                new DomibusRateLimitException("invalid configuration"),
                new IllegalArgumentException("invalid request"),
                new NullPointerException("implementation error"),
                new CancellationException("cancelled request"),
                new RuntimeInterruptedException("interrupted request"),
                new OutOfMemoryError("allocation failed"),
                new HazelcastException("unknown backend error"),
                new HazelcastException(new DomibusRateLimitException("invalid remote configuration")),
                new HazelcastException(new ExecutionException(new IllegalStateException("remote execution failed"))),
                new HazelcastSerializationException("cannot serialize command", new IllegalArgumentException("bad value")),
                new HazelcastException(new HazelcastInstanceNotActiveException()),
                new CompletionException(new HazelcastClientOfflineException()),
                new TargetDisconnectedException("invalid remote configuration", new DomibusRateLimitException("invalid limit")),
                new OperationTimeoutException("execution error", new NullPointerException("remote bug")),
                new TargetDisconnectedException("serialization failed", new HazelcastSerializationException("invalid command")),
                new OperationTimeoutException("cancelled request", new CancellationException("cancelled")),
                new TargetDisconnectedException("interrupted request", new InterruptedException("interrupted")),
                new TargetDisconnectedException("interrupted channel", new ClosedByInterruptException()),
                new OperationTimeoutException("allocation failed", new OutOfMemoryError("no memory")),
                new OperationTimeoutException("nested failure", new TargetDisconnectedException("remote",
                        new IllegalArgumentException("invalid remote argument"))),
                cyclicFailure);
    }

    @SuppressWarnings("unchecked")
    private RateLimiterService failingService(Throwable backendFailure) {
        // Real connection/remote failure timing is nondeterministic: inject only the external SDK
        // boundary while retaining production map validation, adapter and core service behavior.
        IMap<String, RateLimiterClusterState> map = mock(IMap.class);
        when(map.executeOnKey(anyString(), any())).thenThrow(backendFailure);
        HazelcastInstance member = mock(HazelcastInstance.class);
        when(member.getConfig()).thenReturn(new Config());
        when(member.<String, RateLimiterClusterState>getMap(anyString())).thenReturn(map);
        return service(member);
    }

    private RateLimiterService service(HazelcastInstance member) {
        HazelcastRateLimiterStorage storage = new HazelcastRateLimiterStorage(member,
                RateLimiterHazelcastMapConfiguration.builder().mapName("rate-limiter-storage-failure")
                        .backupCount(1).timeToLiveSeconds(0).maxIdleSeconds(0).build());
        return new DefaultRateLimiterService(storage,
                Clock.fixed(Instant.parse("2026-10-05T10:00:00Z"), ZoneOffset.UTC));
    }

    private static Config memberConfiguration() {
        Config config = new Config().setClusterName("rate-limiter-storage-failure-" + UUID.randomUUID());
        config.setProperty("hazelcast.phone.home.enabled", "false");
        config.setProperty("hazelcast.shutdownhook.enabled", "false");
        config.setProperty("hazelcast.wait.seconds.before.join", "0");
        config.setProperty("hazelcast.operation.thread.count", "2");
        config.setProperty("hazelcast.operation.generic.thread.count", "2");
        config.setProperty("hazelcast.io.input.thread.count", "1");
        config.setProperty("hazelcast.io.output.thread.count", "1");
        config.setProperty("hazelcast.partition.count", "17");
        config.getNetworkConfig().setPort(0).setPortAutoIncrement(false);
        config.getNetworkConfig().getInterfaces().setEnabled(true).addInterface("127.0.0.1");
        config.getNetworkConfig().getJoin().getAutoDetectionConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(true);
        return config;
    }
}
