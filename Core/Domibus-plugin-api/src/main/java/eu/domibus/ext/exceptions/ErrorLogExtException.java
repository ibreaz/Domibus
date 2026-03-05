package eu.domibus.ext.exceptions;

/**
 * Exception for error log operations.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class ErrorLogExtException extends DomibusServiceExtException {

    public ErrorLogExtException(String message) {
        super(DomibusErrorCode.DOM_001, message);
    }

    public ErrorLogExtException(String message, Throwable cause) {
        super(DomibusErrorCode.DOM_001, message, cause);
    }
}
