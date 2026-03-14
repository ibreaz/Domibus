package eu.domibus.ext.services;

/**
 * Internal bridging contract used to generate Domibus message identifiers.
 *
 * This is consumed by EXT delegates and implemented in Domibus core.
 */
public interface MessageIdGeneratorExtService {

    /**
     * Generates a Domibus-compliant message identifier.
     *
     * @return generated message identifier
     */
    String generateMessageId();
}
