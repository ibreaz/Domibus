package eu.domibus.ext.services;

import eu.domibus.ext.domain.DomainDTO;

import java.util.Optional;

/**
 * @author Ion Perpegel
 * @since 4.1.1
 * <p>
 * The interface implemented by the plugins, external modules(DSS) and domibus msh delegate
 * Used to expose all (configuration) property metadata and for getting and setting properties at runtime
 */
public interface DomibusPropertyManagerExt extends DomibusPropertyMetadataManagerExt {
    String DOMAINS_HOME = "domains";
    String PLUGINS_CONFIG_HOME = "plugins/config";
    String EXTENSIONS_CONFIG_HOME = "extensions/config";

    /**
     * Returns the current property value for the current domain
     *
     * @param propertyName the property name whose value is requested
     * @return the current property value
     */
    default String getKnownPropertyValue(String propertyName) {
        return null;
    }

    /**
     * Returns the current property value for the current domain
     *
     * @param propertyName the property name whose value is requested
     * @return the current property value as Integer
     */
    default Integer getKnownIntegerPropertyValue(String propertyName) {
        return null;
    }

    /**
     * Returns the current property value for the current domain
     *
     * @param propertyName the property name whose value is requested
     * @return the current property value as Boolean
     */
    default Boolean getKnownBooleanPropertyValue(String propertyName) {
        return null;
    }

    /**
     * Replaces/Sets the current property value in the current domain
     *
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     */
    default void setKnownPropertyValue(String propertyName, String propertyValue) {
    }

    /**
     * Replaces/Sets the current boolean property value in the current domain
     *
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     */
    default void setKnownBooleanPropertyValue(String propertyName, Boolean propertyValue) {
    }

    /**
     * Replaces/Sets the current integer property value in the current domain
     *
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     */
    default void setKnownIntegerPropertyValue(String propertyName, Integer propertyValue) {
    }

    /**
     * Replaces/Sets the current long property value in the current domain
     *
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     */
    default void setKnownLongPropertyValue(String propertyName, Long propertyValue) {
    }

    /**
     * Replaces/Sets the current decimal property value in the current domain
     *
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     */
    default void setKnownDecimalPropertyValue(String propertyName, Double propertyValue) {
    }

    /**
     * Replaces/Sets the current property value on the specified domain
     *
     * @param domainCode    the domain on which the property value is set
     * @param propertyName  the property name whose value is set
     * @param propertyValue the new property value
     * @param broadcast     Specifies if the property change needs to be broadcasted to all nodes in the cluster
     */
    void setKnownPropertyValue(String domainCode, String propertyName, String propertyValue, boolean broadcast);

    /**
     * Replaces/Sets the current boolean property value on the specified domain
     *
     * @param domainCode the domain on which the property value is set
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     * @param broadcast Specifies if the property change needs to be broadcasted to all nodes in the cluster
     */
    default void setKnownBooleanPropertyValue(String domainCode, String propertyName, Boolean propertyValue, boolean broadcast) {
    }

    /**
     * Replaces/Sets the current integer property value on the specified domain
     *
     * @param domainCode the domain on which the property value is set
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     * @param broadcast Specifies if the property change needs to be broadcasted to all nodes in the cluster
     */
    default void setKnownIntegerPropertyValue(String domainCode, String propertyName, Integer propertyValue, boolean broadcast) {
    }

    /**
     * Replaces/Sets the current long property value on the specified domain
     *
     * @param domainCode the domain on which the property value is set
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     * @param broadcast Specifies if the property change needs to be broadcasted to all nodes in the cluster
     */
    default void setKnownLongPropertyValue(String domainCode, String propertyName, Long propertyValue, boolean broadcast) {
    }

    /**
     * Replaces/Sets the current decimal property value on the specified domain
     *
     * @param domainCode the domain on which the property value is set
     * @param propertyName the property name whose value is set
     * @param propertyValue the new property value
     * @param broadcast Specifies if the property change needs to be broadcasted to all nodes in the cluster
     */
    default void setKnownDecimalPropertyValue(String domainCode, String propertyName, Double propertyValue, boolean broadcast) {
    }

    /**
     * Returns the current property value for the specified domain
     *
     * @param domainCode   the domain on which the property value is requested
     * @param propertyName the property name whose value is requested
     * @return the current property value
     */
    String getKnownPropertyValue(String domainCode, String propertyName);

    /**
     * The name of the property file in ST mode or of the general properties in MT mode
     *
     * @return the file name
     */
    String getConfigurationFileName();

    /**
     * The name of the property file of the specified domain in MT mode
     *
     * @param domain the domain whose property name we want
     * @return the name of the file
     */
    Optional<String> getConfigurationFileName(DomainDTO domain);

    /**
     * Loads the property file of the specified domain in domibus property provider
     *
     * @param domain
     */
    void loadProperties(DomainDTO domain);

    void removeProperties(DomainDTO domain);
}
