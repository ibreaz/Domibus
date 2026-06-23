package eu.domibus.core.property;

import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;

import java.util.List;
import java.util.Map;

/**
 * @author Ion Perpegel
 * @since 4.1.1
 * <p>
 * Service used by ConfigurationPropertyResource, responsible with getting and setting of domibus props that can be changed at runtime
 */
public interface DomibusPropertyResourceHelper {

    /**
     * Retrieves all properties from MSH and plugins filtered by the parameters
     *
     * @param filterAttributes all attributes by which to filter and sort
     * @return the list of the properties: metadata and value
     */
    List<DomibusProperty> getAllProperties(DomibusPropertiesFilter filterAttributes);

    /**
     * Sets the property with specified name to the specified value
     *
     * @param name  name of the property
     * @param value the new value
     * @param isDomain the domain of global property
     * */
    void setPropertyValue(String name, boolean isDomain, String value) throws DomibusPropertyException;

    /**
     * Retrieves the property metadata along with its current value
     * @param propertyName the name of the property
     * @return Metadata and the current value
     */
    DomibusProperty getProperty(String propertyName);

    List<DomibusPropertyMetadata> getChildrenPropertyMetadata(String parentPropertyName);

    List<DomibusProperty> createChildProperties(String parentPropertyName, String suffix, Map<String, String> propertyValues, boolean isDomain);

    void deleteChildProperties(String parentPropertyName, String suffix, boolean isDomain);

    String getPasswordProperty(String propertyName);
}
