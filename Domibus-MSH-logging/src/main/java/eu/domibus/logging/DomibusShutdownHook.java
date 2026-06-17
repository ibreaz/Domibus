package eu.domibus.logging;

import ch.qos.logback.core.hook.DefaultShutdownHook;
import ch.qos.logback.core.util.Duration;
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

    @Override
    public void run() {
        this.setDelay(Duration.buildBySeconds(5));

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
