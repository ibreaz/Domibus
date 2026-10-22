package eu.domibus.core.pmode.provider.dynamicdiscovery;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.core.crypto.TLSGenericSSLContextImpl;
import eu.europa.ec.dynamicdiscovery.core.fetcher.FetcherResponse;
import eu.europa.ec.dynamicdiscovery.core.fetcher.impl.DefaultURLFetcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @since 5.2.2
 * @author Cosmin Baciu *
 */
public class DynamicDiscoveryHttpClientConcurrencyIT extends AbstractTomcatTestIT {

    private static final int THREAD_COUNT = 6;
    private static final int WAIT_TIMEOUT_SECONDS = 10;
    private static final String RESPONSE_BODY = "SMP metadata";

    private HttpServer httpServer;
    private ExecutorService serverExecutor;
    private ExecutorService clientExecutor;

    @Autowired
    private ObjectProvider<DefaultURLFetcher> urlFetchers;

    @Autowired
    private DomibusHttpRoutePlanner domibusHttpRoutePlanner;

    @Autowired
    private TLSGenericSSLContextImpl tlsGenericSSLContext;

    @AfterEach
    void tearDown() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
        if (serverExecutor != null) {
            serverExecutor.shutdownNow();
        }
        if (clientExecutor != null) {
            clientExecutor.shutdownNow();
        }
    }

    @Test
    @Timeout(30)
    void shouldFetchConcurrentlyUsingTheConfiguredConnectionPool() throws Exception {
        int maxConnectionsTotal = domibusPropertyProvider.getIntegerProperty(
                DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_TOTAL);
        int maxConnectionsPerRoute = domibusPropertyProvider.getIntegerProperty(
                DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_PER_ROUTE);

        // Use the values loaded by the real Spring property provider instead of changing global test state.
        // Both pool limits must allow every worker to hold a connection to the same route concurrently.
        assertTrue(maxConnectionsTotal >= THREAD_COUNT,
                () -> DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_TOTAL
                        + " must be at least " + THREAD_COUNT + " for this test");
        assertTrue(maxConnectionsPerRoute >= THREAD_COUNT,
                () -> DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_PER_ROUTE
                        + " must be at least " + THREAD_COUNT + " for this test");

        exerciseConcurrentFetches();
    }

    private void exerciseConcurrentFetches() throws Exception {
        // The handler holds every response until it has received one request from each client thread.
        // This makes overlapping requests observable instead of relying on timing or artificial sleeps.
        ConcurrentRequestHandler requestHandler = new ConcurrentRequestHandler(THREAD_COUNT);
        startHttpServer(requestHandler);

        URI metadataUri = URI.create("http://127.0.0.1:" + httpServer.getAddress().getPort() + "/metadata");

        // workersReady confirms that every task has reached the starting line. startRequests then releases
        // all tasks together, maximizing contention for connections from the shared fetcher's pool.
        CountDownLatch workersReady = new CountDownLatch(THREAD_COUNT);
        CountDownLatch startRequests = new CountDownLatch(1);
        clientExecutor = Executors.newFixedThreadPool(THREAD_COUNT);

        // All client tasks intentionally share this single fetcher. The regression occurred when the connection
        // manager owned by a shared fetcher could not lease more than one connection at the same time.
        try (DefaultURLFetcher urlFetcher = createUrlFetcher()) {
            List<Future<String>> responses = new ArrayList<>();
            for (int index = 0; index < THREAD_COUNT; index++) {
                responses.add(clientExecutor.submit(
                        () -> fetch(urlFetcher, metadataUri, workersReady, startRequests)));
            }

            assertTrue(workersReady.await(WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "Not all client threads were ready");
            startRequests.countDown();

            // The server keeps every response blocked until all requests arrive. A single-connection
            // manager cannot complete this latch, whereas the configured pool can lease all six connections.
            boolean allRequestsArrivedBeforeAnyResponse =
                    requestHandler.awaitAllRequests(WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            requestHandler.releaseResponses();

            // Waiting for every future also propagates any exception raised by a client thread to the test.
            for (Future<String> response : responses) {
                assertEquals(RESPONSE_BODY,
                        response.get(WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            assertTrue(allRequestsArrivedBeforeAnyResponse,
                    () -> "Expected " + THREAD_COUNT + " simultaneous requests, but observed at most "
                            + requestHandler.getMaximumConcurrentRequests());
            assertEquals(THREAD_COUNT, requestHandler.getMaximumConcurrentRequests());
        } finally {
            // Unblock tasks and server handlers even when an assertion or HTTP request fails, so the test
            // cannot leave threads waiting on either latch.
            startRequests.countDown();
            requestHandler.releaseResponses();
        }
    }

    private void startHttpServer(ConcurrentRequestHandler requestHandler) throws IOException {
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/metadata", requestHandler::handle);

        // HttpServer otherwise uses its implementation-specific default executor. A dedicated thread per
        // expected request ensures the test server itself does not serialize the incoming requests.
        serverExecutor = Executors.newFixedThreadPool(THREAD_COUNT);
        httpServer.setExecutor(serverExecutor);
        httpServer.start();
    }

    private DefaultURLFetcher createUrlFetcher() throws Exception {
        // Resolve the prototype through Spring, just as the production Dynamic Discovery service does. This
        // applies the current Domibus properties through DynamicDiscoveryHttpClientConfigurer.
        return urlFetchers.getObject(
                domibusHttpRoutePlanner,
                null,
                tlsGenericSSLContext.getNewTLSGenericSSLContext(),
                tlsGenericSSLContext.getSupportedProtocols(),
                null,
                null,
                null,
                null,
                null);
    }

    private String fetch(DefaultURLFetcher urlFetcher,
                         URI metadataUri,
                         CountDownLatch workersReady,
                         CountDownLatch startRequests) throws Exception {
        // Signal that this task is ready before waiting for the coordinated start.
        workersReady.countDown();
        if (!startRequests.await(WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start the concurrent requests");
        }

        // Every task invokes the same fetcher instance. Consuming and closing the response stream ensures
        // the leased connection is returned to the pool after the request completes.
        FetcherResponse response = urlFetcher.fetch(metadataUri);
        try (InputStream inputStream = response.getInputStream()) {
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static class ConcurrentRequestHandler {

        private final byte[] responseBody = RESPONSE_BODY.getBytes(StandardCharsets.UTF_8);
        private final CountDownLatch requestsReceived;
        private final CountDownLatch releaseResponses = new CountDownLatch(1);
        private final AtomicInteger activeRequests = new AtomicInteger();
        private final AtomicInteger maximumConcurrentRequests = new AtomicInteger();

        private ConcurrentRequestHandler(int expectedRequestCount) {
            requestsReceived = new CountDownLatch(expectedRequestCount);
        }

        private void handle(HttpExchange exchange) throws IOException {
            // Count requests while they are held open so the test can assert the maximum real overlap.
            int concurrentRequests = activeRequests.incrementAndGet();
            maximumConcurrentRequests.accumulateAndGet(concurrentRequests, Math::max);
            requestsReceived.countDown();

            try {
                // No response is sent until the test has observed all expected concurrent requests.
                releaseResponses.await();
                exchange.sendResponseHeaders(200, responseBody.length);
                exchange.getResponseBody().write(responseBody);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                activeRequests.decrementAndGet();
                exchange.close();
            }
        }

        private boolean awaitAllRequests(long timeout, TimeUnit timeUnit) throws InterruptedException {
            return requestsReceived.await(timeout, timeUnit);
        }

        private void releaseResponses() {
            releaseResponses.countDown();
        }

        private int getMaximumConcurrentRequests() {
            return maximumConcurrentRequests.get();
        }
    }
}
