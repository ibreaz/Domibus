package eu.domibus.tomcat.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.io.PrintStream;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Verifies process diagnostics without starting Spring, a database, or a broker.
 * Started daemons have short deadlines and are joined before restoring stderr.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@ResourceLock(Resources.SYSTEM_ERR)
class TomcatShutdownWatchdogTest {

    private final DomibusShutdownService domibusShutdownService = mock(DomibusShutdownService.class);

    private final InheritableThreadLocal<String> inheritedContext = new InheritableThreadLocal<>();

    private final BlockingQueue<Diagnostic> diagnostics = new LinkedBlockingQueue<>();

    private final CountDownLatch bannerPrinted = new CountDownLatch(1);

    private final AtomicReference<Thread> watchdogThread = new AtomicReference<>();

    private PrintStream originalError;

    private boolean watchdogStarted;

    private boolean interruptAfterBudgetWarning;

    @BeforeEach
    void captureProcessDiagnostics() {
        originalError = System.err;
        PrintStream errorOutput = mock(PrintStream.class);
        doAnswer(invocation -> {
            String message = invocation.getArgument(0);
            Thread currentThread = Thread.currentThread();
            if (!"domibus-shutdown-watchdog".equals(currentThread.getName())) {
                return null;
            }
            watchdogThread.set(currentThread);
            long emittedNanos = System.nanoTime();
            String inheritedValue = inheritedContext.get();
            Diagnostic diagnostic = new Diagnostic(message, emittedNanos, inheritedValue, currentThread.isInterrupted(),
                    currentThread.isDaemon(), currentThread.getContextClassLoader());
            diagnostics.add(diagnostic);
            if (message.contains("ERROR: DOMIBUS GRACEFUL SHUTDOWN TIMEOUT — ACTION REQUIRED")) {
                bannerPrinted.countDown();
            } else if (interruptAfterBudgetWarning) {
                currentThread.interrupt();
            }
            return null;
        }).when(errorOutput).println(anyString());
        System.setErr(errorOutput);
        when(domibusShutdownService.isEnabled()).thenReturn(true);
        when(domibusShutdownService.getTimeoutSeconds()).thenReturn(1L);
    }

    @AfterEach
    void finishTheDaemonAndRestoreStderr() throws InterruptedException {
        try {
            if (watchdogStarted) {
                boolean finished = bannerPrinted.await(5, TimeUnit.SECONDS);
                assertTrue(finished, "The watchdog must finish before stderr is restored");
                Thread thread = watchdogThread.get();
                thread.join(3000);
                assertFalse(thread.isAlive());
            }
        } finally {
            inheritedContext.remove();
            System.setErr(originalError);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-1", "86401"})
    void rejectsMissingOrOutOfRangeWarningDelay(String seconds) {
        MockEnvironment mockEnvironment = new MockEnvironment();
        if (seconds != null) {
            mockEnvironment.setProperty("domibus.shutdown.timeout.warning.delay", seconds);
        }

        assertThrows(DomibusPropertyException.class,
                () -> new TomcatShutdownWatchdog(domibusShutdownService, mockEnvironment));
    }

    @Test
    void warnsAtTheBudgetAndWaitsTheConfiguredExtraTimeBeforeTheBanner() throws InterruptedException {
        inheritedContext.set("application request context");
        // The coordinator has already started the shutdown clock before the watchdog observes it.
        long elapsedShutdownMillis = 250L;
        when(domibusShutdownService.elapsedMillis()).thenReturn(elapsedShutdownMillis);
        long elapsedShutdownNanos = TimeUnit.MILLISECONDS.toNanos(elapsedShutdownMillis);
        long shutdownStartedNanos = System.nanoTime() - elapsedShutdownNanos;
        TomcatShutdownWatchdog tomcatShutdownWatchdog = startWatchdog("1");
        tomcatShutdownWatchdog.start();

        Diagnostic warning = awaitDiagnostic();
        long warningElapsedNanos = warning.emittedNanos() - shutdownStartedNanos;
        assertTrue(warningElapsedNanos >= TimeUnit.SECONDS.toNanos(1));
        assertTrue(warning.message().contains("WARN: Domibus shutdown budget [1 seconds] has expired"));

        Diagnostic banner = awaitDiagnostic();
        long bannerElapsedNanos = banner.emittedNanos() - shutdownStartedNanos;
        assertTrue(bannerElapsedNanos >= TimeUnit.SECONDS.toNanos(2));
        assertTrue(banner.message().contains("ERROR: DOMIBUS GRACEFUL SHUTDOWN TIMEOUT — ACTION REQUIRED"));
        assertTrue(banner.message().contains("Additional wait for JVM exit: 1 seconds"));
        assertTrue(banner.message().contains("supervisor must forcibly terminate it"));
        verify(domibusShutdownService, never()).beginShutdown();
        verify(domibusShutdownService, times(1)).getTimeoutSeconds();
        verify(domibusShutdownService, times(1)).elapsedMillis();
        assertTrue(warning.daemon());
        ClassLoader platformClassLoader = ClassLoader.getPlatformClassLoader();
        assertSame(platformClassLoader, warning.contextClassLoader());
        assertNull(warning.inheritedValue());
    }

    @Test
    void anEarlierShutdownSignalDoesNotRenewEitherDeadline() throws InterruptedException {
        when(domibusShutdownService.getTimeoutSeconds()).thenReturn(2L);
        when(domibusShutdownService.elapsedMillis()).thenReturn(3000L);
        startWatchdog("1");

        Diagnostic warning = diagnostics.poll(1, TimeUnit.SECONDS);
        Diagnostic banner = diagnostics.poll(1, TimeUnit.SECONDS);

        assertNotNull(warning, "The existing shutdown budget has already expired");
        assertNotNull(banner, "The additional delay has also elapsed and must not be renewed");
        assertTrue(banner.message().contains("Configured shutdown timeout: 2 seconds"));
    }

    @Test
    void interruptionDoesNotSuppressOrAdvanceTheFinalWarning() throws InterruptedException {
        when(domibusShutdownService.elapsedMillis()).thenReturn(1000L);
        interruptAfterBudgetWarning = true;
        long startedNanos = System.nanoTime();
        startWatchdog("1");
        awaitDiagnostic();

        Diagnostic banner = awaitDiagnostic();
        long bannerElapsedNanos = banner.emittedNanos() - startedNanos;
        assertTrue(bannerElapsedNanos >= TimeUnit.SECONDS.toNanos(1));
        assertTrue(banner.interrupted());
    }

    private Diagnostic awaitDiagnostic() throws InterruptedException {
        Diagnostic diagnostic = diagnostics.poll(3, TimeUnit.SECONDS);
        assertNotNull(diagnostic, "The shutdown watchdog did not print its diagnostic");
        return diagnostic;
    }

    private TomcatShutdownWatchdog startWatchdog(String warningDelaySeconds) {
        MockEnvironment mockEnvironment = warningEnvironment(warningDelaySeconds);
        TomcatShutdownWatchdog tomcatShutdownWatchdog = new TomcatShutdownWatchdog(domibusShutdownService, mockEnvironment);
        watchdogStarted = true;
        tomcatShutdownWatchdog.start();
        return tomcatShutdownWatchdog;
    }

    private MockEnvironment warningEnvironment(String seconds) {
        return new MockEnvironment().withProperty("domibus.shutdown.timeout.warning.delay", seconds);
    }

    private record Diagnostic(String message, long emittedNanos, String inheritedValue, boolean interrupted,
                              boolean daemon, ClassLoader contextClassLoader) {
    }
}
