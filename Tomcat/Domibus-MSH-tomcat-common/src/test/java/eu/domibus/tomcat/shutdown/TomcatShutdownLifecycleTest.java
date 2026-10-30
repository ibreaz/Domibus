package eu.domibus.tomcat.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import eu.domibus.core.shutdown.DomibusShutdownFilter;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.core.spring.DomibusContextLoaderListener;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.context.support.GenericWebApplicationContext;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Exercises shutdown ordering with an isolated real Tomcat connector.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class TomcatShutdownLifecycleTest {

    @TempDir
    Path directory;

    @Test
    void failedStartupReleasesApplicationResourcesButLeavesTomcatRunning() throws Exception {
        int connectorPort;
        try (Application application = new Application(directory, 5)) {
            application.failStartupAfterResourceCreation();

            application.start();

            assertFalse(application.getGenericWebApplicationContext().isActive());
            assertEquals(LifecycleState.STOPPED, application.getStandardContext().getState());
            assertTrue(application.getEvents().contains("application resource destroyed"));
            assertTrue(application.getEvents().contains("logging stopped"));
            assertEquals(LifecycleState.STARTED, application.getServerState());
            HttpResponse<String> response = application.requestOnNewConnection("/services/msh");
            assertEquals(404, response.statusCode(), "Tomcat remains reachable after the Domibus deployment fails");
            connectorPort = application.getConnectorPort();
        }

        // The explicit Tomcat teardown above releases its connector; application failure alone does not.
        assertThrows(IOException.class, () -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", connectorPort), 1000);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"server", "service"})
    void freshMshProbesAreRejectedDuringGraceWhileAcceptedRequestCanFinish(String stoppingContainer) throws Exception {
        try (Application application = new Application(directory, 12, 6)) {
            application.start();
            CompletableFuture<HttpResponse<String>> initialRequest = application.request("/services/msh");
            HttpResponse<String> initialResponse = initialRequest.get(3, TimeUnit.SECONDS);
            assertEquals(200, initialResponse.statusCode());
            CompletableFuture<HttpResponse<String>> response = application.request();
            boolean requestEntered = application.getRequestEntered().await(3, TimeUnit.SECONDS);
            assertTrue(requestEntered);
            Future<?> stopped = application.stop(stoppingContainer);
            await().atMost(Duration.ofSeconds(3)).until(application.getDomibusShutdownService()::isStopping);

            // Let the real stop proceed without blocking a lifecycle callback. This is well beyond
            // the initial BEFORE_STOP window and Tomcat's default 2000ms servlet unload delay.
            boolean servletDestroyed = application.getServletDestroyed().await(2500, TimeUnit.MILLISECONDS);
            assertFalse(servletDestroyed);
            HttpResponse<String> probeBeforeCompletion = application.requestOnNewConnection("/services/msh");
            assertEquals(503, probeBeforeCompletion.statusCode());
            assertTrue(probeBeforeCompletion.headers().firstValue("Retry-After").isEmpty());
            assertTrue(application.getDomibusShutdownService().gracePeriodRemainingMillis() > 0);

            application.getReleaseRequest().countDown();
            HttpResponse<String> completedResponse = response.get(2, TimeUnit.SECONDS);
            assertEquals(200, completedResponse.statusCode());

            // A later fresh connection must also receive 503 throughout the remaining grace.
            servletDestroyed = application.getServletDestroyed().await(500, TimeUnit.MILLISECONDS);
            assertFalse(servletDestroyed);
            HttpResponse<String> probeAfterCompletion = application.requestOnNewConnection("/services/msh");
            assertEquals(503, probeAfterCompletion.statusCode());
            assertTrue(application.getDomibusShutdownService().gracePeriodRemainingMillis() > 0);

            stopped.get(8, TimeUnit.SECONDS);
            assertFalse(application.getDestroyedBeforeRequestFinished().get());
            assertEquals(List.of("request finished", "servlet destroyed", "application resource destroyed", "logging stopped"), application.getEvents());
            assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, application.getDomibusShutdownCoordinator().getOutcome());
        }
    }

    @Test
    void anUntrackedRequestDoesNotPreventPreparationAfterGrace() throws Exception {
        try (Application application = new Application(directory, 5)) {
            application.start();
            CompletableFuture<HttpResponse<String>> response = application.request();
            boolean requestEntered = application.getRequestEntered().await(3, TimeUnit.SECONDS);
            assertTrue(requestEntered);

            boolean shutdownPrepared = application.getDomibusShutdownCoordinator().prepareShutdownWithinDeadline();

            assertTrue(shutdownPrepared, "Best-effort grace does not track whether an HTTP request is still running");
            assertFalse(response.isDone());
            assertTrue(application.getGenericWebApplicationContext().isActive());
            application.getReleaseRequest().countDown();
            HttpResponse<String> completedResponse = response.get(3, TimeUnit.SECONDS);
            assertEquals(200, completedResponse.statusCode());
        }
    }

    @Test
    void earlyStopAndContextCloseShareOneDeadlineWhenAProviderCannotStop() throws Exception {
        try (Application application = new Application(directory, 1)) {
            CountDownLatch releaseProvider = new CountDownLatch(1);
            application.blockListenerShutdown(releaseProvider);
            application.start();
            long started = System.nanoTime();

            try {
                try {
                    Future<?> stopped = application.stop();
                    stopped.get(2500, TimeUnit.MILLISECONDS);
                } catch (ExecutionException expected) {
                    // Tomcat may propagate the bridge's rejected stop through its service lifecycle.
                }

                long stopElapsedNanos = System.nanoTime() - started;
                long stopElapsedMillis = TimeUnit.NANOSECONDS.toMillis(stopElapsedNanos);
                assertTrue(stopElapsedMillis < 5000, "Tomcat's stop must return at the application deadline");
                long shutdownElapsedMillis = application.getDomibusShutdownService().elapsedMillis();
                assertTrue(shutdownElapsedMillis >= 800);
                long retryStarted = System.nanoTime();
                boolean shutdownPrepared = application.getDomibusShutdownCoordinator().prepareShutdownWithinDeadline();
                assertFalse(shutdownPrepared);
                long retryElapsedNanos = System.nanoTime() - retryStarted;
                long retryElapsedMillis = TimeUnit.NANOSECONDS.toMillis(retryElapsedNanos);
                assertTrue(retryElapsedMillis < 500,
                        "Later lifecycle callbacks must reuse the previous preparation outcome and deadline");
                assertTrue(application.getGenericWebApplicationContext().isActive(), "Incomplete provider shutdown must preserve the Spring dependencies");
                assertEquals(1, application.getServletDestroyed().getCount(), "Failed provider shutdown must prevent servlet destruction");
                assertThrows(Exception.class, application.getStandardContext()::destroy);
                assertEquals(1, application.getServletDestroyed().getCount(), "A subsequent destroy must also preserve the servlet");
                assertTrue(application.getGenericWebApplicationContext().isActive());
                assertFalse(application.getEvents().contains("application resource destroyed"));
                assertFalse(application.getEvents().contains("logging stopped"));
                assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, application.getDomibusShutdownCoordinator().getOutcome());
            } finally {
                releaseProvider.countDown();
            }
        }
    }

    private static final class Application implements AutoCloseable {
        private final Tomcat tomcat = new Tomcat();

        private final StandardContext standardContext;

        private final GenericWebApplicationContext genericWebApplicationContext = new GenericWebApplicationContext();

        private final DomibusShutdownService domibusShutdownService;

        private final DomibusShutdownCoordinator domibusShutdownCoordinator;

        private final TomcatShutdownLifecycleListener tomcatShutdownLifecycleListener;

        private final List<String> events = new CopyOnWriteArrayList<>();

        private final CountDownLatch requestEntered = new CountDownLatch(1);

        private final CountDownLatch releaseRequest = new CountDownLatch(1);

        private final CountDownLatch servletDestroyed = new CountDownLatch(1);

        private final AtomicBoolean requestFinished = new AtomicBoolean();

        private final AtomicBoolean destroyedBeforeRequestFinished = new AtomicBoolean();

        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

        private Application(Path directory, int timeoutSeconds) throws IOException {
            this(directory, timeoutSeconds, 0);
        }

        private Application(Path directory, int timeoutSeconds, int gracePeriodSeconds) throws IOException {
            Path webroot = Files.createDirectory(directory.resolve("webroot"));
            tomcat.setBaseDir(directory.resolve("tomcat").toString());
            tomcat.setPort(0);
            tomcat.setHostname("127.0.0.1");
            tomcat.getConnector().setProperty("address", "127.0.0.1");
            standardContext = (StandardContext) tomcat.addContext("/domibus", webroot.toString());
            standardContext.setParentClassLoader(getClass().getClassLoader());
            String configuredTimeout = Integer.toString(timeoutSeconds);
            String configuredGracePeriod = Integer.toString(gracePeriodSeconds);
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("domibus.environment.server.name", "tomcat")
                    .withProperty("domibus.shutdown.timeout", configuredTimeout)
                    .withProperty("domibus.shutdown.grace.period", configuredGracePeriod);
            domibusShutdownService = new DomibusShutdownService(environment);
            domibusShutdownCoordinator = new DomibusShutdownCoordinator(genericWebApplicationContext, domibusShutdownService);
            TomcatShutdownWatchdog tomcatShutdownWatchdog = mock(TomcatShutdownWatchdog.class);
            tomcatShutdownLifecycleListener = new TomcatShutdownLifecycleListener(domibusShutdownCoordinator, tomcatShutdownWatchdog);
            genericWebApplicationContext.registerBean("shutdownService", DomibusShutdownService.class, () -> domibusShutdownService);
            genericWebApplicationContext.registerBean("shutdownCoordinator", DomibusShutdownCoordinator.class, () -> domibusShutdownCoordinator);
            genericWebApplicationContext.registerBean("tomcatShutdownBridge", TomcatShutdownLifecycleListener.class,
                    () -> tomcatShutdownLifecycleListener);
            genericWebApplicationContext.registerBean("database", DisposableBean.class, () -> () -> events.add("application resource destroyed"));
            DomibusContextLoaderListener contextLoaderListener = new DomibusContextLoaderListener(genericWebApplicationContext, null) {
                @Override
                protected void shutdownLogging() {
                    // Failed startup uses the unmanaged cleanup path; preserve the test JVM's logging.
                    events.add("logging stopped");
                }

                @Override
                protected void shutdownLoggingContext() {
                    // Keep the test JVM's logging alive; the separate logging suite verifies flushing.
                    events.add("logging stopped");
                }
            };
            standardContext.addApplicationLifecycleListener(contextLoaderListener);
            HttpServlet servlet = new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    requestEntered.countDown();
                    while (releaseRequest.getCount() != 0) {
                        try {
                            if (!releaseRequest.await(15, TimeUnit.SECONDS)) throw new IOException("Test request did not finish");
                        } catch (InterruptedException ignored) {
                            // Only the test's release latch determines when the untracked request finishes.
                        }
                    }
                    events.add("request finished");
                    requestFinished.set(true);
                    response.getWriter().println("completed");
                }

                @Override
                public void destroy() {
                    destroyedBeforeRequestFinished.set(!requestFinished.get());
                    events.add("servlet destroyed");
                    servletDestroyed.countDown();
                }
            };
            Tomcat.addServlet(standardContext, "slow", servlet).setLoadOnStartup(1);
            standardContext.addServletMappingDecoded("/slow", "slow");
            HttpServlet mshServlet = new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.getWriter().println("ready");
                }
            };
            Tomcat.addServlet(standardContext, "msh", mshServlet).setLoadOnStartup(1);
            standardContext.addServletMappingDecoded("/services/msh", "msh");
            FilterDef filter = new FilterDef();
            filter.setFilterName("domibusShutdownFilter");
            DomibusShutdownFilter domibusShutdownFilter = new DomibusShutdownFilter(domibusShutdownService);
            filter.setFilter(domibusShutdownFilter);
            standardContext.addFilterDef(filter);
            FilterMap mapping = new FilterMap();
            mapping.setFilterName("domibusShutdownFilter");
            mapping.addURLPattern("/*");
            mapping.setDispatcher("REQUEST");
            standardContext.addFilterMapBefore(mapping);
        }

        private CountDownLatch getRequestEntered() {
            return requestEntered;
        }

        private void failStartupAfterResourceCreation() {
            genericWebApplicationContext.registerBean("invalidBrokerConfiguration", Object.class, () -> {
                throw new DomibusPropertyException("activeMQ.persistent must be true for shared-store embedded HA");
            }, beanDefinition -> beanDefinition.setDependsOn("database"));
        }

        private void blockListenerShutdown(CountDownLatch releaseProvider) {
            DefaultMessageListenerContainer listener = mock(DefaultMessageListenerContainer.class);
            doAnswer(invocation -> {
                while (releaseProvider.getCount() != 0) {
                    try {
                        releaseProvider.await();
                    } catch (InterruptedException ignored) {
                        // The provider deliberately outlives the bounded coordinator wait.
                    }
                }
                return null;
            }).when(listener).shutdown();
            genericWebApplicationContext.registerBean("blockedListener", DefaultMessageListenerContainer.class, () -> listener);
        }

        private CountDownLatch getReleaseRequest() {
            return releaseRequest;
        }

        private CountDownLatch getServletDestroyed() {
            return servletDestroyed;
        }

        private DomibusShutdownService getDomibusShutdownService() {
            return domibusShutdownService;
        }

        private DomibusShutdownCoordinator getDomibusShutdownCoordinator() {
            return domibusShutdownCoordinator;
        }

        private AtomicBoolean getDestroyedBeforeRequestFinished() {
            return destroyedBeforeRequestFinished;
        }

        private List<String> getEvents() {
            return events;
        }

        private GenericWebApplicationContext getGenericWebApplicationContext() {
            return genericWebApplicationContext;
        }

        private StandardContext getStandardContext() {
            return standardContext;
        }

        private LifecycleState getServerState() {
            return tomcat.getServer().getState();
        }

        private int getConnectorPort() {
            return tomcat.getConnector().getLocalPort();
        }

        private void start() throws Exception {
            tomcat.start();
        }

        private CompletableFuture<HttpResponse<String>> request() {
            return request("/slow");
        }

        private CompletableFuture<HttpResponse<String>> request(String path) {
            URI uri = URI.create("http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/domibus" + path);
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse.BodyHandler<String> bodyHandler = HttpResponse.BodyHandlers.ofString();
            return httpClient.sendAsync(request, bodyHandler);
        }

        private HttpResponse<String> requestOnNewConnection(String path) throws IOException, InterruptedException {
            URI uri = URI.create("http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/domibus" + path);
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(1)).GET().build();
            HttpResponse.BodyHandler<String> bodyHandler = HttpResponse.BodyHandlers.ofString();
            // Each client owns a separate connection pool, so a probe cannot reuse an accepted socket.
            try (HttpClient probeClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build()) {
                return probeClient.send(request, bodyHandler);
            }
        }

        private Future<?> stop() {
            return stop("server");
        }

        private Future<?> stop(String stoppingContainer) {
            return executorService.submit(() -> {
                if ("service".equals(stoppingContainer)) {
                    tomcat.getService().stop();
                } else {
                    tomcat.stop();
                }
                return null;
            });
        }

        @Override
        public void close() throws Exception {
            releaseRequest.countDown();
            executorService.shutdown();
            boolean executorTerminated = executorService.awaitTermination(15, TimeUnit.SECONDS);
            assertTrue(executorTerminated);
            httpClient.close();
            // Production retains dependencies when a managed provider cannot stop. This test
            // teardown removes the bridge after releasing its synthetic request/provider.
            standardContext.removeLifecycleListener(tomcatShutdownLifecycleListener);
            if (standardContext.getState().isAvailable() || standardContext.getState() == LifecycleState.FAILED) standardContext.stop();
            if (tomcat.getServer().getState().isAvailable() || tomcat.getServer().getState() == LifecycleState.FAILED) tomcat.stop();
            if (tomcat.getServer().getState() != LifecycleState.DESTROYED) tomcat.destroy();
            genericWebApplicationContext.close();
        }
    }
}
