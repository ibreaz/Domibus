package eu.domibus.core.property;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.ext.services.DomibusPropertyManagerExt;

import java.util.Map;

public interface GlobalPropertyMetadataManager {

    /**
     * Returns the shared metadata inventory, internal and from external modules.
     * Runtime composable child entries may belong to another domain. Use
     * {@link #hasKnownProperty(String)} when listing properties in the current context;
     * aggregate validation and metadata materialization need the complete inventory.
     *
     * @return Map<String, DomibusPropertyMetadata> the map of property metadata
     */
    Map<String, DomibusPropertyMetadata> getAllProperties();

    /**
        * Returns the metadata for a given propertyName from the preloaded metadata maps.
     *
     * @param propertyName
     * @return DomibusPropertyMetadata
     */
    DomibusPropertyMetadata getPropertyMetadata(String propertyName);

    /**
     * Determines if a property is managed internally by the domibus property provider or by an external property manager (like dss or plugins)
     *
     * @param propertyName the name of the property
     * @return null in case it is an internal property; external module property manager, in case of an external property
     * @throws DomibusPropertyException in case the property is not found anywhere
     */
    DomibusPropertyManagerExt getManagerForProperty(String propertyName) throws DomibusPropertyException;

    /**
     * Checks whether a property exists in the current domain, or in the global/super
     * scope when the domain context is null. Dynamic composable children must exist
     * in that scope, including any fallback permitted by their metadata.
     *
     * @param propertyName the name of the property to check
     * @return true if it exists; otherwise false
     */
    boolean hasKnownProperty(String propertyName);

    /**
     * Checks if the name represents a composable type of property in a broad sense (any suffix is accepted) and returns the source/parent metadata
     *
     * @param propertyName the name
     * @return the source metadata, if composable; otherwise null
     */
    DomibusPropertyMetadata getComposableProperty(String propertyName);

    /**
     * Materializes concrete child metadata entries for all declared children of a composable parent
     * and the provided runtime suffix, even before any values exist for those children.
     *
     * @param parentPropertyName the composable parent property name
     * @param suffix the concrete runtime suffix
     */
    void materializeComposableChildrenForSuffix(String parentPropertyName, String suffix);

    void materializeComposableChildrenForProperty(String propertyName);

    void removeComposableChildrenForSuffix(String parentPropertyName, String suffix);

    void removeComposableChildrenForProperty(String propertyName);

    /**
     * Rebuilds the metadata maps so runtime composable children stay synchronized with the current property bag.
     */
    void refreshMetadata();

}
