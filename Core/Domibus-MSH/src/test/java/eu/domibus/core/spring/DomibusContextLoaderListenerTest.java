package eu.domibus.core.spring;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.logging.RecordingLogAppender;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import eu.domibus.core.shutdown.DomibusShutdownService;
import jakarta.servlet.ServletContextEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.support.GenericWebApplicationContext;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusContextLoaderListenerTest {

    @Test
    void closesApplicationThenPluginClassLoaderThenLoggingExactlyOnce() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(10);
        try (GenericWebApplicationContext context = application(service, closed)) {
            DomibusShutdownCoordinator coordinator = context.getBean(DomibusShutdownCoordinator.class);
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);

            listener.contextDestroyed(event);
            listener.contextDestroyed(event);

            assertEquals(List.of("application resource", "plugin classloader", "logging"), closed);
            assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, coordinator.getOutcome());
            assertFalse(context.isActive());
            verify(plugins).close();
        }
    }

    @Test
    void keepsDependenciesAndLoggingAvailableDuringTheFixedGracePeriod() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(5, 1);
        CountDownLatch intakeStopped = new CountDownLatch(1);
        try (GenericWebApplicationContext context = application(service, closed);
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            DefaultMessageListenerContainer consumer = mock(DefaultMessageListenerContainer.class);
            doAnswer(invocation -> {
                intakeStopped.countDown();
                return null;
            }).when(consumer).shutdown();
            context.getBeanFactory().registerSingleton("consumer", consumer);
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);

            Future<?> shutdown = executor.submit(() -> listener.contextDestroyed(event));
            boolean intakeStoppedInTime = intakeStopped.await(2, TimeUnit.SECONDS);
            assertTrue(intakeStoppedInTime);
            assertTrue(context.isActive());
            assertTrue(closed.isEmpty());
            assertFalse(shutdown.isDone());
            shutdown.get(3, TimeUnit.SECONDS);

            assertEquals(List.of("application resource", "plugin classloader", "logging"), closed);
        }
    }

    @Test
    void incompleteListenerShutdownPreservesDependenciesPluginClassesAndLogging() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(1);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        try (GenericWebApplicationContext context = application(service, closed)) {
            DefaultMessageListenerContainer consumer = mock(DefaultMessageListenerContainer.class);
            doAnswer(invocation -> {
                while (releaseProvider.getCount() != 0) {
                    try {
                        releaseProvider.await();
                    } catch (InterruptedException ignored) {
                        // Model a provider which cannot finish its native shutdown before the deadline.
                    }
                }
                return null;
            }).when(consumer).shutdown();
            context.getBeanFactory().registerSingleton("consumer", consumer);
            DomibusShutdownCoordinator coordinator = context.getBean(DomibusShutdownCoordinator.class);
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);
            try {
                long started = System.nanoTime();

                listener.contextDestroyed(event);

                long elapsedNanos = System.nanoTime() - started;
                long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
                assertTrue(elapsedMillis < 5000, "The callback must return at the deadline");
                assertTrue(context.isActive());
                assertTrue(closed.isEmpty());
                assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
                verify(plugins, never()).close();
            } finally {
                releaseProvider.countDown();
            }
        }
    }

    @Test
    void incompleteStartupStillReleasesPluginClassesAndLogging() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        GenericWebApplicationContext context = new GenericWebApplicationContext();
        MockServletContext mockServletContext = new MockServletContext();
        context.setServletContext(mockServletContext);
        PluginClassLoader plugins = pluginClassLoader(context, closed);
        RecordingListener listener = new RecordingListener(context, plugins, closed);

        ServletContextEvent event = new ServletContextEvent(context.getServletContext());
        assertDoesNotThrow(() -> listener.contextDestroyed(event));

        assertEquals(List.of("plugin classloader", "logging"), closed);
        verify(plugins).close();
    }

    @Test
    void failedStartupReleasesBeansAndExplainsThatTomcatMustBeStoppedBeforeRelaunching() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusPropertyException configurationFailure = new DomibusPropertyException("Invalid broker configuration");
        Logger logger = (Logger) LoggerFactory.getLogger(DomibusContextLoaderListener.class);
        Level previousLevel = logger.getLevel();
        RecordingLogAppender appender = new RecordingLogAppender();
        appender.start();
        logger.setLevel(Level.ERROR);
        logger.addAppender(appender);
        try (GenericWebApplicationContext context = new GenericWebApplicationContext()) {
            MockServletContext servletContext = new MockServletContext();
            context.setServletContext(servletContext);
            context.registerBean("initializedResource", DisposableBean.class,
                    () -> () -> closed.add("application resource"));
            context.registerBean("invalidConfiguration", Object.class, () -> {
                throw configurationFailure;
            }, definition -> definition.setDependsOn("initializedResource"));
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(servletContext);

            BeanCreationException startupFailure = assertThrows(BeanCreationException.class,
                    () -> listener.contextInitialized(event));

            assertSame(configurationFailure, startupFailure.getMostSpecificCause());
            assertFalse(context.isActive());
            assertEquals(List.of("application resource"), closed);
            List<ILoggingEvent> events = appender.getEvents();
            assertEquals(1, events.size());
            ILoggingEvent diagnostic = events.get(0);
            assertTrue(diagnostic.getFormattedMessage().contains("application server has not been stopped"));
            assertTrue(diagnostic.getFormattedMessage().contains("shutdown.sh"));
            assertNotNull(diagnostic.getThrowableProxy());

            listener.contextDestroyed(event);

            assertEquals(List.of("application resource", "plugin classloader", "logging"), closed);
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    @Test
    void applicationTeardownSharesTheDeadlineAndLoggingWaitsForBlockedResourceCleanup() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(1);
        CountDownLatch resourceStopping = new CountDownLatch(1);
        CountDownLatch releaseResource = new CountDownLatch(1);
        GenericWebApplicationContext context = new GenericWebApplicationContext();
        MockServletContext mockServletContext = new MockServletContext();
        context.setServletContext(mockServletContext);
        DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
        context.registerBean("shutdownService", DomibusShutdownService.class, () -> service);
        context.registerBean("shutdownCoordinator", DomibusShutdownCoordinator.class, () -> coordinator);
        context.registerBean("slowResource", DisposableBean.class, () -> () -> {
            resourceStopping.countDown();
            boolean resourceReleased = releaseResource.await(3, TimeUnit.SECONDS);
            assertTrue(resourceReleased);
            closed.add("application resource");
        });
        context.refresh();
        PluginClassLoader plugins = pluginClassLoader(context, closed);
        RecordingListener listener = new RecordingListener(context, plugins, closed);
        ServletContextEvent event = new ServletContextEvent(context.getServletContext());
        listener.contextInitialized(event);
        try {
            long started = System.nanoTime();

            listener.contextDestroyed(event);

            boolean resourceStopStarted = resourceStopping.await(0, TimeUnit.SECONDS);

            assertTrue(resourceStopStarted);
            long elapsedNanos = System.nanoTime() - started;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            assertTrue(elapsedMillis < 5000, "The callback must return at the deadline");
            assertTrue(closed.isEmpty());
            assertTrue(service.isStopping());
            assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
        } finally {
            releaseResource.countDown();
            boolean loggingStopped = listener.getLoggingStopped().await(2, TimeUnit.SECONDS);
            assertTrue(loggingStopped);
            context.close();
        }
        assertEquals(List.of("application resource", "plugin classloader", "logging"), closed);
    }

    @Test
    void blockedInitialLogCannotPreventTheShutdownDeadlineFromStarting() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(1);
        CountDownLatch loggingEntered = new CountDownLatch(1);
        CountDownLatch releaseLogging = new CountDownLatch(1);
        AtomicReference<Thread> shutdownWorker = new AtomicReference<>();
        Logger logger = (Logger) LoggerFactory.getLogger(DomibusContextLoaderListener.class);
        Level previousLevel = logger.getLevel();
        AppenderBase<ILoggingEvent> blocked = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                if (!event.getFormattedMessage().equals("DomibusContextLoaderListener contextDestroyed")) return;
                shutdownWorker.set(Thread.currentThread());
                loggingEntered.countDown();
                while (releaseLogging.getCount() != 0) {
                    try {
                        releaseLogging.await();
                    } catch (InterruptedException ignored) {
                        // Simulate a full async queue whose downstream sink is unresponsive.
                    }
                }
            }
        };
        blocked.start();
        logger.setLevel(Level.INFO);
        logger.addAppender(blocked);
        try (GenericWebApplicationContext context = application(service, closed);
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);
            try {
                Future<?> stopped = executor.submit(() -> listener.contextDestroyed(event));
                boolean loggingStarted = loggingEntered.await(2, TimeUnit.SECONDS);
                assertTrue(loggingStarted);

                stopped.get(5, TimeUnit.SECONDS);

                assertTrue(service.isStopping());
                assertTrue(context.isActive());
                assertTrue(closed.isEmpty());
            } finally {
                releaseLogging.countDown();
                Thread worker = shutdownWorker.get();
                if (worker != null) {
                    worker.join(2000);
                    assertFalse(worker.isAlive(), "Expired shutdown preparation should finish without starting teardown");
                }
            }
            assertTrue(context.isActive());
            assertTrue(closed.isEmpty());
            assertEquals(1, listener.getLoggingStopped().getCount());
        } finally {
            releaseLogging.countDown();
            logger.detachAppender(blocked);
            logger.setLevel(previousLevel);
            blocked.stop();
        }
    }

    @Test
    void finalOutcomeWaitsUntilLoggingFinishesStopping() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(10);
        CountDownLatch loggingEntered = new CountDownLatch(1);
        CountDownLatch releaseLogging = new CountDownLatch(1);
        try (GenericWebApplicationContext context = new GenericWebApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            MockServletContext mockServletContext = new MockServletContext();
            context.setServletContext(mockServletContext);
            DomibusShutdownCoordinator shutdownCoordinator = new DomibusShutdownCoordinator(context, service);
            DomibusShutdownCoordinator coordinator = spy(shutdownCoordinator);
            doAnswer(invocation -> {
                closed.add("final outcome");
                return invocation.callRealMethod();
            }).when(coordinator).printOutcome();
            context.registerBean("shutdownService", DomibusShutdownService.class, () -> service);
            context.registerBean("shutdownCoordinator", DomibusShutdownCoordinator.class, () -> coordinator);
            context.registerBean("databaseConnectionPool", DisposableBean.class,
                    () -> () -> closed.add("application resource"));
            context.refresh();
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            DomibusContextLoaderListener listener = new DomibusContextLoaderListener(context, plugins) {
                @Override
                protected void shutdownLoggingContext() {
                    loggingEntered.countDown();
                    try {
                        boolean loggingReleased = releaseLogging.await(3, TimeUnit.SECONDS);
                        assertTrue(loggingReleased);
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(failure);
                    }
                    closed.add("logging");
                }
            };
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);
            Future<?> stopped = executor.submit(() -> listener.contextDestroyed(event));
            try {
                boolean loggingStarted = loggingEntered.await(2, TimeUnit.SECONDS);
                assertTrue(loggingStarted);
                assertFalse(stopped.isDone());
                verify(coordinator, never()).printOutcome();
            } finally {
                releaseLogging.countDown();
                stopped.get(2, TimeUnit.SECONDS);
            }

            verify(coordinator).printOutcome();
            assertEquals(List.of("application resource", "plugin classloader", "logging", "final outcome"), closed);
        }
    }

    @Test
    void blockedLoggingStopDoesNotExtendTheContainerCallbackDeadline() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(1);
        CountDownLatch loggingEntered = new CountDownLatch(1);
        CountDownLatch releaseLogging = new CountDownLatch(1);
        try (GenericWebApplicationContext context = application(service, closed)) {
            DomibusShutdownCoordinator coordinator = context.getBean(DomibusShutdownCoordinator.class);
            PluginClassLoader plugins = pluginClassLoader(context, closed);
            RecordingListener listener = new RecordingListener(context, plugins, closed) {
                @Override
                protected void shutdownLoggingContext() {
                    loggingEntered.countDown();
                    try {
                        boolean loggingReleased = releaseLogging.await(10, TimeUnit.SECONDS);
                        assertTrue(loggingReleased);
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(failure);
                    }
                    super.shutdownLoggingContext();
                }
            };
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);
            try {
                long started = System.nanoTime();

                listener.contextDestroyed(event);

                long elapsedNanos = System.nanoTime() - started;
                long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
                assertTrue(elapsedMillis < 3000, "A blocked appender must not extend the container callback deadline");
                assertEquals(0, loggingEntered.getCount());
                assertEquals(1, listener.getLoggingStopped().getCount());
                assertEquals(List.of("application resource", "plugin classloader"), closed);
                assertEquals(DomibusShutdownCoordinator.Outcome.TIMED_OUT, coordinator.getOutcome());
            } finally {
                releaseLogging.countDown();
                boolean loggingStopped = listener.getLoggingStopped().await(2, TimeUnit.SECONDS);
                assertTrue(loggingStopped);
            }
        }
    }

    @Test
    void pluginClassLoaderReleaseFailureProducesFailedOutcomeBeforeLoggingStops() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        DomibusShutdownService service = service(10);
        try (GenericWebApplicationContext context = application(service, closed)) {
            DomibusShutdownCoordinator coordinator = context.getBean(DomibusShutdownCoordinator.class);
            PluginClassLoader plugins = mock(PluginClassLoader.class);
            IOException closeFailure = new IOException("Plugin jar could not be released");
            doThrow(closeFailure).when(plugins).close();
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);

            listener.contextDestroyed(event);

            assertEquals(List.of("application resource", "logging"), closed);
            assertEquals(DomibusShutdownCoordinator.Outcome.FAILED, coordinator.getOutcome());
        }
    }

    @Test
    void otherApplicationServersKeepLegacyCleanupAfterPluginClassLoaderFailure() throws Exception {
        List<String> closed = new CopyOnWriteArrayList<>();
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "weblogic");
        DomibusShutdownService service = new DomibusShutdownService(mockEnvironment);
        try (GenericWebApplicationContext context = application(service, closed)) {
            PluginClassLoader plugins = mock(PluginClassLoader.class);
            IOException closeFailure = new IOException("Plugin jar could not be released");
            doThrow(closeFailure).when(plugins).close();
            RecordingListener listener = new RecordingListener(context, plugins, closed);
            ServletContextEvent event = new ServletContextEvent(context.getServletContext());
            listener.contextInitialized(event);

            assertDoesNotThrow(() -> listener.contextDestroyed(event));

            assertEquals(List.of("application resource", "logging"), closed);
        }
    }

    private DomibusShutdownService service(long seconds) {
        return service(seconds, 0);
    }

    private DomibusShutdownService service(long seconds, long gracePeriodSeconds) {
        String timeoutSeconds = Long.toString(seconds);
        String graceSeconds = Long.toString(gracePeriodSeconds);
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", timeoutSeconds)
                .withProperty("domibus.shutdown.grace.period", graceSeconds);
        return new DomibusShutdownService(mockEnvironment);
    }

    private GenericWebApplicationContext application(DomibusShutdownService service, List<String> closed) {
        GenericWebApplicationContext context = new GenericWebApplicationContext();
        MockServletContext mockServletContext = new MockServletContext();
        context.setServletContext(mockServletContext);
        DomibusShutdownCoordinator coordinator = new DomibusShutdownCoordinator(context, service);
        context.registerBean("shutdownService", DomibusShutdownService.class, () -> service);
        context.registerBean("shutdownCoordinator", DomibusShutdownCoordinator.class, () -> coordinator);
        context.registerBean("databaseConnectionPool", DisposableBean.class, () -> () -> {
            closed.add("application resource");
        });
        context.refresh();
        return context;
    }

    private PluginClassLoader pluginClassLoader(GenericWebApplicationContext context, List<String> closed) throws Exception {
        PluginClassLoader plugins = mock(PluginClassLoader.class);
        doAnswer(invocation -> {
            assertFalse(context.isActive());
            closed.add("plugin classloader");
            return null;
        }).when(plugins).close();
        return plugins;
    }

    private static class RecordingListener extends DomibusContextLoaderListener {
        private final List<String> closed;

        private final CountDownLatch loggingStopped = new CountDownLatch(1);

        private RecordingListener(GenericWebApplicationContext context, PluginClassLoader plugins, List<String> closed) {
            super(context, plugins);
            this.closed = closed;
        }

        private CountDownLatch getLoggingStopped() {
            return loggingStopped;
        }

        @Override
        protected void shutdownLogging() {
            closed.add("logging");
            loggingStopped.countDown();
        }

        @Override
        protected void shutdownLoggingContext() {
            closed.add("logging");
            loggingStopped.countDown();
        }
    }
}
