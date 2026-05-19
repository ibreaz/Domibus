package eu.domibus.api.security;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;

/**
 * Raised when the caller is authenticated but does not own the requested message.
 */
public class OutOfScopeMessageAccessException extends AuthenticationException {

    public OutOfScopeMessageAccessException(String message) {
        super(DomibusCoreErrorCode.DOM_002, message);
    }

    public OutOfScopeMessageAccessException(String message, Throwable cause) {
        super(DomibusCoreErrorCode.DOM_002, message, cause);
    }
}