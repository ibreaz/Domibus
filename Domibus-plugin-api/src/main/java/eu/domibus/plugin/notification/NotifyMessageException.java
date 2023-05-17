package eu.domibus.plugin.notification;

/**
 * @author idragusa
 * @since 5.0.5
 */
public class NotifyMessageException extends RuntimeException {

    public NotifyMessageException() {
    }

    public NotifyMessageException(String message) {
        super(message);
    }

    public NotifyMessageException(String message, Throwable cause) {
        super(message, cause);
    }

    public NotifyMessageException(Throwable cause) {
        super(cause);
    }
}
