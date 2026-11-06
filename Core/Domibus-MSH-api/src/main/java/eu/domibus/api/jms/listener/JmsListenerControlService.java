package eu.domibus.api.jms.listener;

/**
 * Controls the JMS listeners present at the time of the request across all domains on this server.
 * Administrative commands exclude the cluster command listener and are rejected once shutdown begins.
 */
public interface JmsListenerControlService {

    /** Requests a stop and returns a snapshot without waiting for in-flight work to finish. */
    JmsListenerControlStatus stop();

    /** Requests a start for every eligible listener that is stopped, regardless of how it was stopped. */
    JmsListenerControlStatus start();

    /** Returns the current server's snapshot, including the cluster command listener. */
    JmsListenerControlStatus getStatus();
}
