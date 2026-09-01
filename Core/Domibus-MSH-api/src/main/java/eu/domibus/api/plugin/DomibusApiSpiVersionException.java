package eu.domibus.api.plugin;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;

/**
 * Exception thrown when a deployed plugin or SPI implementation fails version compatibility validation at startup.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public class DomibusApiSpiVersionException extends DomibusCoreException {

    public DomibusApiSpiVersionException(DomibusCoreErrorCode dce, String message) {
        super(dce, message);
    }

    public DomibusApiSpiVersionException(DomibusCoreErrorCode dce, String message, Throwable cause) {
        super(dce, message, cause);
    }

    public DomibusApiSpiVersionException(String message) {
        super(DomibusCoreErrorCode.DOM_001, message);
    }

    public DomibusApiSpiVersionException(String message, Throwable cause) {
        super(DomibusCoreErrorCode.DOM_001, message, cause);
    }
}
