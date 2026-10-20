package eu.domibus.tomcat.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SHUTDOWN_TIMEOUT_WARNING_DELAY;

/**
 * Reports a dedicated Tomcat JVM that remains alive after whole-server shutdown starts.
 * The daemon survives application teardown and never terminates the process itself.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class TomcatShutdownWatchdog {

    private final DomibusShutdownService domibusShutdownService;

    private final long warningDelaySeconds;

    private final AtomicBoolean started = new AtomicBoolean();

    public TomcatShutdownWatchdog(DomibusShutdownService domibusShutdownService, Environment environment) {
        this.domibusShutdownService = domibusShutdownService;
        Long warningDelaySeconds = environment.getProperty(DOMIBUS_SHUTDOWN_TIMEOUT_WARNING_DELAY, Long.class);
        if (warningDelaySeconds == null || warningDelaySeconds < 0 || warningDelaySeconds > TimeUnit.DAYS.toSeconds(1)) {
            throw new DomibusPropertyException(DOMIBUS_SHUTDOWN_TIMEOUT_WARNING_DELAY + " must be between 0 and 86400 seconds");
        }
        this.warningDelaySeconds = warningDelaySeconds;
    }

    /**
     * Observes the shutdown deadline already initialized by the coordinator.
     * Called only for Server BEFORE_STOP, never for a service stop or application reload.
     */
    public void start() {
        if (!domibusShutdownService.isEnabled() || !started.compareAndSet(false, true)) {
            return;
        }
        long timeoutSeconds = domibusShutdownService.getTimeoutSeconds();
        long elapsedMillis = domibusShutdownService.elapsedMillis();
        long elapsedNanos = TimeUnit.MILLISECONDS.toNanos(elapsedMillis);
        long startedNanos = System.nanoTime() - elapsedNanos;
        long additionalDelaySeconds = warningDelaySeconds;
        // Capture only timing values: the daemon must not access Spring or application logging after teardown.
        Runnable warningTask = () -> reportShutdownTimeout(startedNanos, timeoutSeconds, additionalDelaySeconds);
        Thread thread = new Thread(null, warningTask, "domibus-shutdown-watchdog", 0, false);
        thread.setDaemon(true);
        // Tomcat's webapp thread cleanup must not interrupt this process-level diagnostic.
        thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
        thread.start();
    }

    private static void reportShutdownTimeout(long startedNanos, long timeoutSeconds, long warningDelaySeconds) {
        long timeoutNanos = TimeUnit.SECONDS.toNanos(timeoutSeconds);
        long shutdownDeadlineNanos = startedNanos + timeoutNanos;
        waitUntil(shutdownDeadlineNanos);
        System.err.println("WARN: Domibus shutdown budget [" + timeoutSeconds
                + " seconds] has expired and the Tomcat JVM is still running. Allowing an additional ["
                + warningDelaySeconds + " seconds] for JVM exit before reporting that administrator action is required.");

        long warningDelayNanos = TimeUnit.SECONDS.toNanos(warningDelaySeconds);
        long warningDeadlineNanos = shutdownDeadlineNanos + warningDelayNanos;
        waitUntil(warningDeadlineNanos);
        long elapsedNanos = System.nanoTime() - startedNanos;
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
        // Continued execution proves the JVM is alive; a daemon does not keep a successfully stopped JVM running.
        System.err.println("\n======================================================================\n"
                + "ERROR: DOMIBUS GRACEFUL SHUTDOWN TIMEOUT — ACTION REQUIRED\n"
                + "======================================================================\n"
                + "Configured shutdown timeout: " + timeoutSeconds + " seconds\n"
                + "Additional wait for JVM exit: " + warningDelaySeconds + " seconds\n"
                + "Elapsed time: " + elapsedMillis + " milliseconds\n\n"
                + "The shutdown deadline and additional waiting period have expired.\n"
                + "If the Tomcat JVM is still running, the administrator or process\n"
                + "supervisor must forcibly terminate it.\n"
                + "======================================================================");
    }

    private static void waitUntil(long deadlineNanos) {
        boolean interrupted = false;
        try {
            long remainingNanos;
            while ((remainingNanos = deadlineNanos - System.nanoTime()) > 0) {
                try {
                    TimeUnit.NANOSECONDS.sleep(remainingNanos);
                } catch (InterruptedException ex) {
                    // A shutdown interrupt must not suppress the final diagnostic or restart its deadline.
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
