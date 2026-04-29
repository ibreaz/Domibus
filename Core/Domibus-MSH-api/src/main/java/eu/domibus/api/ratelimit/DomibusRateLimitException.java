package eu.domibus.api.ratelimit;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;

/**
 * Exception raised by the Domibus rate limiter.
 */
public class DomibusRateLimitException extends DomibusCoreException {

    public DomibusRateLimitException(String message) {
        super(DomibusCoreErrorCode.DOM_001, message);
    }

    public DomibusRateLimitException(String message, Throwable cause) {
        super(DomibusCoreErrorCode.DOM_001, message, cause);
    }
}
