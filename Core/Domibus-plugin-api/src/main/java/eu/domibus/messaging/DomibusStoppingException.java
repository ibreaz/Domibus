package eu.domibus.messaging;

/**
 * Domibus is shutting down and did not accept a new operation. A rejected submission keeps its input
 * and may be retried on an available node.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class DomibusStoppingException extends RuntimeException {

    public DomibusStoppingException() {
        this("Domibus is stopping; retry the submission on an available node");
    }

    public DomibusStoppingException(String message) {
        super(message);
    }
}
