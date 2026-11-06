package eu.domibus.api.jms.listener;

/** The requested operation conflicts with the current listener or server lifecycle. */
public class JmsListenerControlConflictException extends RuntimeException {

    public JmsListenerControlConflictException(String message) {
        super(message);
    }
}
