package eu.domibus.plugin.ws.property;

import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.core.property.DefaultDomibusConfigurationService;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelper;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import eu.domibus.core.property.PropertyChangeManager;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.plugin.ws.AbstractWSPluginTestIT;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static eu.domibus.core.property.PropertyChangeManager.PROPERTY_VALUE_DELIMITER;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;

class WSPluginPropertyManagerWriteIT extends AbstractWSPluginTestIT {

    private static final String PUSH_RULES_PROPERTY = "wsplugin.push.rules";
    private static final String ENDPOINT_PROPERTY = "wsplugin.push.rules.all.endpoint";
    private static final String TYPE_PROPERTY = "wsplugin.push.rules.all.type";
    private static final String DEFAULT_TYPE_VALUE = "RECEIVE_SUCCESS,RECEIVE_FAIL,SEND_SUCCESS,SEND_FAILURE,MESSAGE_STATUS_CHANGE,SUBMIT_MESSAGE,DELETED,DELETED_BATCH";
    private static final List<String> PUSH_RULE_FILTERED_PROPERTIES = List.of(
            PUSH_RULES_PROPERTY,
            "wsplugin.push.rules.all",
            "wsplugin.push.rules.all.recipient",
            "wsplugin.push.rules.all.action",
            "wsplugin.push.rules.all.serviceType",
            "wsplugin.push.rules.all.serviceValue",
            ENDPOINT_PROPERTY,
            "wsplugin.push.rules.all.retry",
            TYPE_PROPERTY);

    @Autowired
    WSPluginPropertyManager wsPluginPropertyManager;

    @Autowired
    DefaultDomibusConfigurationService domibusConfigurationService;

    @Autowired
    PropertyChangeManager propertyChangeManager;

    @Autowired
    DomainContextExtService domainContextExtService;

    @Autowired
    DomibusPropertyResourceHelper domibusPropertyResourceHelper;

    @Autowired
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Test
    void testKnownDynamicPropertyValue() throws IOException {
        final String domainDefault = "default";
        final String newEndpointValue = "http://localhost:8080/backend-updated";
        final String newTypeValue = "SEND_SUCCESS,DELETED";

        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();

        String oldEndpointValue = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, ENDPOINT_PROPERTY);
        String oldTypeValue = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, TYPE_PROPERTY);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, ENDPOINT_PROPERTY, newEndpointValue, false);
        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, TYPE_PROPERTY, newTypeValue, false);

        String endpointValue = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, ENDPOINT_PROPERTY);
        String typeValue = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, TYPE_PROPERTY);
        String persistedEndpointValue = findPropertyInFile(domain.getCode() + "." + ENDPOINT_PROPERTY, propertyFile);
        String persistedTypeValue = findPropertyInFile(domain.getCode() + "." + TYPE_PROPERTY, propertyFile);

        Assertions.assertEquals(persistedEndpointValue, endpointValue);
        Assertions.assertEquals(persistedTypeValue, typeValue);
        Assertions.assertEquals(newEndpointValue, endpointValue);
        Assertions.assertEquals(newTypeValue, typeValue);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, ENDPOINT_PROPERTY, oldEndpointValue, false);
        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, TYPE_PROPERTY, oldTypeValue, false);
    }

    @Test
    void testKnownDynamicPropertyValueTypeValidation() {
        final String invalidEndpointValue = "this is invalid <";

        DomibusPropertyException ex = Assertions.assertThrows(DomibusPropertyException.class,
                () -> wsPluginPropertyManager.setKnownPropertyValue("default", ENDPOINT_PROPERTY, invalidEndpointValue, false));

        assertThat(ex.getMessage(), containsString(ENDPOINT_PROPERTY));
        assertThat(ex.getMessage(), containsString("type [URI]"));
    }

    @Test
    void testKnownDynamicPropertyValueSetWithoutPriorLookup() throws IOException {
        final String domainDefault = "default";
        final String updatedValue = "RECEIVE_SUCCESS";

        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        String initialValue = StringUtils.defaultIfBlank(findPropertyInFile(domain.getCode() + "." + TYPE_PROPERTY, propertyFile), DEFAULT_TYPE_VALUE);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, TYPE_PROPERTY, updatedValue, false);

        String currentValue = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, TYPE_PROPERTY);
        String persistedValue = findPropertyInFile(domain.getCode() + "." + TYPE_PROPERTY, propertyFile);

        Assertions.assertEquals(updatedValue, currentValue);
        Assertions.assertEquals(updatedValue, persistedValue);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, TYPE_PROPERTY, initialValue, false);
    }

    @Test
    void listFilteredPushRulesProperties() {
        authWithSuper();

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(PUSH_RULES_PROPERTY);
        filter.setShowDomain(true);

        List<DomibusProperty> listedProperties = domibusPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        for (String propertyName : PUSH_RULE_FILTERED_PROPERTIES) {
            Assertions.assertTrue(listedPropertyNames.contains(propertyName));
        }
    }

    @Test
    void globalPropertyMetadataManager_knowsPushRuleProperties() {
        String concreteProperty = ENDPOINT_PROPERTY;

        Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(PUSH_RULES_PROPERTY));
        Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(concreteProperty));

        DomibusPropertyMetadata parentMetadata = globalPropertyMetadataManager.getPropertyMetadata(PUSH_RULES_PROPERTY);
        DomibusPropertyMetadata concreteMetadata = globalPropertyMetadataManager.getPropertyMetadata(concreteProperty);

        Assertions.assertNotNull(parentMetadata);
        Assertions.assertTrue(parentMetadata.isComposable());
        Assertions.assertEquals(PUSH_RULES_PROPERTY, parentMetadata.getName());

        Assertions.assertNotNull(concreteMetadata);
        Assertions.assertEquals(concreteProperty, concreteMetadata.getName());
        Assertions.assertEquals(PUSH_RULES_PROPERTY, concreteMetadata.getParentName());
        Assertions.assertEquals("all.endpoint", concreteMetadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.URI.name(), concreteMetadata.getType());
        Assertions.assertTrue(concreteMetadata.isWritable());
        Assertions.assertFalse(concreteMetadata.isComposable());
    }

    private File getPropertyFile() {
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        String configurationFileName = wsPluginPropertyManager.getConfigurationFileName(domain).get();
        String fullName = domibusConfigurationService.getConfigLocation() + File.separator + configurationFileName;
        return new File(fullName);
    }

    private String findPropertyInFile(String propertyName, File propertyFile) throws IOException {
        List<String> lines = Files.readAllLines(propertyFile.toPath());
        int lineNr = propertyChangeManager.findLineWithProperty(propertyName, lines);
        if (lineNr >= 0) {
            String persistedProperty = lines.get(lineNr);
            return StringUtils.substringAfter(persistedProperty, PROPERTY_VALUE_DELIMITER);
        }
        return null;
    }
}