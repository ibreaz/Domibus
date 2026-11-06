package eu.domibus.weblogic.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.jms.JmsListenerControlServiceImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SHUTDOWN_GRACE_PERIOD;

/**
 * Stops local JMS intake when WebLogic closes the Domibus root context.
 * The grace period gives deliveries already in progress time to finish before Spring destroys beans.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class WebLogicJmsShutdownListener implements ApplicationListener<ContextClosedEvent> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(WebLogicJmsShutdownListener.class);
    private static final long MAX_GRACE_SECONDS = TimeUnit.DAYS.toSeconds(1);

    private final ApplicationContext applicationContext;
    private final JmsListenerControlServiceImpl listenerControlService;
    private final long gracePeriodNanos;
    private final AtomicBoolean shutdownStarted = new AtomicBoolean();

    public WebLogicJmsShutdownListener(ApplicationContext applicationContext, JmsListenerControlServiceImpl listenerControlService,
                                       Environment environment) {
        this.applicationContext = applicationContext;
        this.listenerControlService = listenerControlService;
        String gracePeriod = environment.getRequiredProperty(DOMIBUS_SHUTDOWN_GRACE_PERIOD);
        String invalidValueMessage = DOMIBUS_SHUTDOWN_GRACE_PERIOD + " must be a whole number between 0 and " + MAX_GRACE_SECONDS + " seconds";
        long seconds;
        try {
            seconds = Long.parseLong(gracePeriod.trim());
        } catch (NumberFormatException ex) {
            throw new DomibusPropertyException(invalidValueMessage, ex);
        }
        if (seconds < 0 || seconds > MAX_GRACE_SECONDS) {
            throw new DomibusPropertyException(invalidValueMessage);
        }
        gracePeriodNanos = TimeUnit.SECONDS.toNanos(seconds);
    }

    @Override
    public void onApplicationEvent(ContextClosedEvent event) {
        long startedNanos = System.nanoTime();
        // Child context close events also propagate to this listener in the root context.
        if (event.getApplicationContext() != applicationContext || !shutdownStarted.compareAndSet(false, true)) {
            return;
        }

        LOG.info("Stopping JMS listeners for WebLogic shutdown; grace period is [{}] seconds", TimeUnit.NANOSECONDS.toSeconds(gracePeriodNanos));
        try {
            listenerControlService.stopForShutdown();
        } catch (RuntimeException ex) {
            LOG.error("Could not request all JMS listener stops during WebLogic shutdown", ex);
        }
        long remainingNanos = gracePeriodNanos - (System.nanoTime() - startedNanos);
        if (remainingNanos > 0) {
            try {
                TimeUnit.NANOSECONDS.sleep(remainingNanos);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                LOG.warn("Interrupted during the JMS shutdown grace period; continuing WebLogic shutdown");
            }
        }
        listenerControlService.logPendingShutdownStops();
    }
}
