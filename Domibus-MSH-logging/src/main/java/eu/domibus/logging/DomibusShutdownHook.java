package eu.domibus.logging;

import ch.qos.logback.core.hook.DefaultShutdownHook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Custom shutdown hook that logs information about the shutdown process.
 * Extends the default logback {@link DefaultShutdownHook} to provide visibility
 * into what happens when the JVM is shutting down and the LoggerContext is being stopped.
 *
 * @since 5.1.9
 */
public class DomibusShutdownHook extends DefaultShutdownHook {

    private static final Logger LOG = LoggerFactory.getLogger(DomibusShutdownHook.class);

    // If there are some messages in queue and we Shutdown when work completes
    // then we Force Shutdown and Predestroy takes too much time to finish
    // then the server will say: The server failed to shut down within the configured timeout of 30 seconds. The server process will now exit.
    // and this event is not be executed
    @Override
    public void run() {
        // Not called for Shutdown when work completes
        // This is called only for force shut down // TODO IB write delay
        System.out.println("WLDestroy - Domibus shutdown hook triggered. Stopping LoggerContext [" + context.getName() + "]...");
        System.out.println("WLDestroy - DefaultShutdownHook.delay = " + this.getDelay());
        LOG.info("WLDestroy - Domibus shutdown hook triggered. Stopping LoggerContext [" + context.getName() + "]...");

        long startTime = System.currentTimeMillis();
        super.run();
        long duration = System.currentTimeMillis() - startTime;

        // Use System.out since the LoggerContext may already be stopped at this point
        // Not working
        System.out.println("WLDestroy - Domibus shutdown hook completed. LoggerContext [" + context.getName() + "] stopped in " + duration + " ms.");
        LOG.info("WLDestroy - Domibus shutdown hook completed. LoggerContext [" + context.getName() + "] stopped in " + duration + " ms.");
    }
}
