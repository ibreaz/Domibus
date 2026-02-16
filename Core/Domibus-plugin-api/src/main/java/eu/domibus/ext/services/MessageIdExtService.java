package eu.domibus.ext.services;

/**
 * Exposes Domibus message identifier generation for plugins.
 *
 * @author GitHub Copilot
 * @since 5.2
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
