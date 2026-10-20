package eu.domibus.core.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.shutdown.ShutdownService;
import eu.domibus.messaging.DomibusStoppingException;
import eu.domibus.plugin.environment.DomibusEnvironmentUtil;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SHUTDOWN_GRACE_PERIOD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SHUTDOWN_TIMEOUT;

/**
 * Closes external admission and holds the shared Tomcat shutdown deadline.
 * Accepted work gets a fixed grace period without per-request or per-task accounting.
 * A submission racing with shutdown may pass the admission check; the grace period
 * gives it time to finish but does not guarantee completion.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class DomibusShutdownService implements ShutdownService {

    private final boolean enabled;

    private final long timeoutNanos;

    private final long gracePeriodNanos;

    private volatile boolean stopping;

    /** Published by the volatile stopping flag after the first shutdown signal. */
    private long startedNanos;

    public DomibusShutdownService(Environment environment) {
        enabled = DomibusEnvironmentUtil.INSTANCE.isTomcat(environment);
        if (!enabled) {
            timeoutNanos = 0;
            gracePeriodNanos = 0;
            return;
        }
        Long timeoutSeconds = environment.getProperty(DOMIBUS_SHUTDOWN_TIMEOUT, Long.class);
        if (timeoutSeconds == null || timeoutSeconds <= 0 || timeoutSeconds > TimeUnit.DAYS.toSeconds(1)) {
            throw new DomibusPropertyException(DOMIBUS_SHUTDOWN_TIMEOUT + " must be between 1 and 86400 seconds");
        }
        Long gracePeriodSeconds = environment.getProperty(DOMIBUS_SHUTDOWN_GRACE_PERIOD, Long.class);
        if (gracePeriodSeconds == null || gracePeriodSeconds < 0 || gracePeriodSeconds >= timeoutSeconds) {
            throw new DomibusPropertyException(DOMIBUS_SHUTDOWN_GRACE_PERIOD + " must be zero or greater and less than " + DOMIBUS_SHUTDOWN_TIMEOUT);
        }
        timeoutNanos = TimeUnit.SECONDS.toNanos(timeoutSeconds);
        gracePeriodNanos = TimeUnit.SECONDS.toNanos(gracePeriodSeconds);
    }

    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public boolean isStopping() {
        return stopping;
    }

    public long getTimeoutSeconds() {
        return TimeUnit.NANOSECONDS.toSeconds(timeoutNanos);
    }

    public long getGracePeriodSeconds() {
        return TimeUnit.NANOSECONDS.toSeconds(gracePeriodNanos);
    }

    /** A cheap admission check shared by HTTP requests and every plugin's submitMessage entry point. */
    public void checkSubmissionAllowed() {
        if (stopping) {
            throw new DomibusStoppingException();
        }
    }

    /** Synchronization is confined to shutdown callbacks; submissions only read the volatile flag. */
    public synchronized boolean beginShutdown() {
        if (!enabled || stopping) {
            return false;
        }
        startedNanos = System.nanoTime();
        stopping = true;
        return true;
    }

    public long remainingMillis() {
        return remainingMillis(timeoutNanos);
    }

    public long gracePeriodRemainingMillis() {
        return remainingMillis(gracePeriodNanos);
    }

    public long elapsedMillis() {
        return stopping ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) : 0;
    }

    private long remainingMillis(long durationNanos) {
        if (!stopping) {
            return TimeUnit.NANOSECONDS.toMillis(durationNanos);
        }
        long remainingNanos = durationNanos - (System.nanoTime() - startedNanos);
        return Math.max(0, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
    }
}
