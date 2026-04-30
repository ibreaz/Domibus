package eu.domibus.ext.exceptions;

/**
 * Raised when the caller is authenticated but is not allowed to access the requested message.
 */
public class OutOfScopeMessageAccessExtException extends AuthenticationExtException {

    public OutOfScopeMessageAccessExtException(DomibusErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public OutOfScopeMessageAccessExtException(DomibusErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }

    public OutOfScopeMessageAccessExtException(String message) {
        super(DomibusErrorCode.DOM_002, message);
    }

    public OutOfScopeMessageAccessExtException(String message, Throwable cause) {
        super(DomibusErrorCode.DOM_002, message, cause);
    }
}