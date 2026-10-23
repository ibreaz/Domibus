package eu.domibus.api.property;

import eu.domibus.api.multitenancy.Domain;

/**
 * Reads Domibus properties and adds property updates and property-source loading/removal to
 * {@link DomibusPropertyProvider}.
 *
 * <p>The separate manager eliminates dependency cycles: property writes require task execution
 * and password encryption, while those services read configuration through the provider.
 * Infrastructure must receive the read-only provider bean; consumers that also write request
 * this manager explicitly.</p>
 */
public interface DomibusPropertyManager extends DomibusPropertyProvider {

    /**
     * Replaces/Sets the current property value in the current domain
     * In case the value cannot be set because the property change listener fails, the DomibusPropertyException is raised
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setProperty(String propertyName, String propertyValue) throws DomibusPropertyException;

    /**
     * Replaces/Sets the current boolean property value in the current domain.
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setBooleanProperty(String propertyName, Boolean propertyValue) throws DomibusPropertyException;

    /**
     * Replaces/Sets the current integer property value in the current domain.
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setIntegerProperty(String propertyName, Integer propertyValue) throws DomibusPropertyException;

    /**
     * Replaces/Sets the current long property value in the current domain.
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setLongProperty(String propertyName, Long propertyValue) throws DomibusPropertyException;

    /**
     * Replaces/Sets the current decimal property value in the current domain.
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setDecimalProperty(String propertyName, Double propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new property value for the given property, in the given domain.
     * In case the value cannot be set because the property change listener fails or if the domain is null, the DomibusPropertyException is raised
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setProperty(Domain domain, String propertyName, String propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new boolean property value for the given property, in the given domain.
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setBooleanProperty(Domain domain, String propertyName, Boolean propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new integer property value for the given property, in the given domain.
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setIntegerProperty(Domain domain, String propertyName, Integer propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new long property value for the given property, in the given domain.
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setLongProperty(Domain domain, String propertyName, Long propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new decimal property value for the given property, in the given domain.
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails
     */
    void setDecimalProperty(Domain domain, String propertyName, Double propertyValue) throws DomibusPropertyException;

    /**
     * Sets a new property value for the given property, in the given domain.
     * In case the value cannot be set because the property change listener fails or if the domain is null, the DomibusPropertyException is raised
     *
     * @param domain        the domain of the property
     * @param propertyName  the name of the property
     * @param propertyValue the new value of the property
     * @param broadcast     Specifies if the property change needs to be broadcasted to all nodes in the cluster
     * @throws DomibusPropertyException in case the value cannot be set because the property change listener fails or if the domain is null
     */
    void setProperty(Domain domain, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException;

    void loadProperties(Domain domain);

    void loadProperties(Domain domain, String propertiesFilePath);

    void removeProperties(Domain domibusDomain);

    void removeProperties(Domain domibusDomain, String propertiesFilePath);
}
