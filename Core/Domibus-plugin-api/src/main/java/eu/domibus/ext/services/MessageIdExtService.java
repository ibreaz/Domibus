package eu.domibus.ext.services;

/**
 * Exposes Domibus message identifier generation for plugins.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface MessageIdExtService {

    /**
     * Generates a Domibus-compliant message identifier.
     * Format is controlled by Domibus core generator and configured suffix.
     *
     * @return generated message identifier
     */
    String generateMessageId();
}
