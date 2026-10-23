package eu.domibus.core.property;

import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.property.DomibusPropertyMetadata;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Shared value decoding and password masking for Add and Change cluster commands.
 */
@Component
public class PropertyCommandHelper {

    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;

    public PropertyCommandHelper(GlobalPropertyMetadataManager globalPropertyMetadataManager) {
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
    }

    public String getPropertyValue(Map<String, String> commandProperties) {
        // Domibus does not permit setting a property value to null
        // so, if it is null here, it means Weblogic transformed an empty value to null when propagating it via Oracle database;
        // we need to correct it back
        // Add and Change accept empty values; null here does not mean Delete.
        return StringUtils.defaultString(commandProperties.get(CommandProperty.PROPERTY_VALUE));
    }

    public String getPropertyValueForLog(String propertyName, String propertyValue) {
        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        return metadata.getTypeAsEnum() == DomibusPropertyMetadata.Type.PASSWORD ? "******" : propertyValue;
    }
}
