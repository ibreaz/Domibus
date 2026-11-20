package eu.domibus.ext.domain;

/**
 * Thrown when a plugin or SPI version resource path occurs more than once on the component classpath.
 *
 * @author Ion Perpegel
 * @since 5.2.2.1
 */
public class DomibusVersionMetadataException extends RuntimeException {

    /**
     * Creates an exception describing the invalid version metadata.
     *
     * @param message the resource path and details of the conflict
     */
    public DomibusVersionMetadataException(String message) {
        super(message);
    }
}
