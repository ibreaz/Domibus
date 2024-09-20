package eu.domibus.core.util.file;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;

/**
 * @author François Gautier
 * @since 5.2
 */
public class DomibusFileException extends DomibusCoreException {

    public DomibusFileException(String message, Throwable cause) {
        super(DomibusCoreErrorCode.DOM_001, message, cause);
    }
}
