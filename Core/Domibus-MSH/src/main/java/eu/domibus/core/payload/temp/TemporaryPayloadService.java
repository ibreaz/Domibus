package eu.domibus.core.payload.temp;

import eu.domibus.api.multitenancy.Domain;

import java.util.function.BooleanSupplier;

/**
 * @author Cosmin Baciu
 * @since 4.1.2
 */
public interface TemporaryPayloadService {

    void cleanTemporaryPayloads(Domain domain, BooleanSupplier shouldStop);

    /**
     * Returns the absolute location of a temporary directory on the local file system.
     * A relative location is resolved against the Domibus config location; an absolute or blank location is returned unchanged.
     *
     * @param location the configured location
     * @return the absolute location
     */
    String getAbsoluteLocation(String location);
}
