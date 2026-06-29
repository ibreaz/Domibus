package eu.domibus.plugin.ws.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.core.property.*;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static eu.domibus.core.property.PropertyChangeManager.PROPERTY_VALUE_DELIMITER;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;

class WSPluginPropertyManagerWriteIT extends AbstractWSPluginTestIT {

    private static final String PUSH_RULES_PROPERTY = "wsplugin.push.rules";
    private static final String RULE_TITLE_PROPERTY = "wsplugin.push.rules.all";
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
    void testKnownDynamicMiddlePropertyValue() throws IOException {
        final String domainDefault = "default";
        final String newRuleTitle = "Updated rule title";

        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();

        String oldRuleTitle = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, RULE_TITLE_PROPERTY);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, RULE_TITLE_PROPERTY, newRuleTitle, false);

        String currentRuleTitle = wsPluginPropertyManager.getKnownPropertyValue(domainDefault, RULE_TITLE_PROPERTY);
        String persistedRuleTitle = findPropertyInFile(domain.getCode() + "." + RULE_TITLE_PROPERTY, propertyFile);

        Assertions.assertEquals(newRuleTitle, currentRuleTitle);
        Assertions.assertEquals(newRuleTitle, persistedRuleTitle);

        wsPluginPropertyManager.setKnownPropertyValue(domainDefault, RULE_TITLE_PROPERTY, oldRuleTitle, false);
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

        DomibusProperty middleRuleProperty = listedProperties.stream()
                .filter(property -> RULE_TITLE_PROPERTY.equals(property.getMetadata().getName()))
                .findFirst()
                .orElseThrow();

        Assertions.assertTrue(middleRuleProperty.getMetadata().isWritable());
        Assertions.assertFalse(middleRuleProperty.getMetadata().isComposable());
    }

    @Test
    void listFilteredPushRulesProperties_returnsParentRowAndAllChildFields() {
        authWithSuper();

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(PUSH_RULES_PROPERTY);
        filter.setShowDomain(true);

        List<DomibusProperty> listedProperties = domibusPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertEquals(PUSH_RULE_FILTERED_PROPERTIES.size(), listedPropertyNames.size());
        Assertions.assertTrue(listedPropertyNames.containsAll(PUSH_RULE_FILTERED_PROPERTIES));

        DomibusProperty parentProperty = listedProperties.stream()
                .filter(property -> PUSH_RULES_PROPERTY.equals(property.getMetadata().getName()))
                .findFirst()
                .orElseThrow();

        Assertions.assertTrue(parentProperty.getMetadata().isComposable());
        Assertions.assertTrue(parentProperty.getMetadata().isDomain());
        Assertions.assertTrue(parentProperty.getMetadata().isWritable());
    }

    @Test
    void listFilteredPushRulesProperties_whenWritableOnly_returnsParentRowAndAllChildFields() {
        authWithSuper();

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(PUSH_RULES_PROPERTY);
        filter.setShowDomain(true);
        filter.setWritable(true);

        List<DomibusProperty> listedProperties = domibusPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertEquals(PUSH_RULE_FILTERED_PROPERTIES.size(), listedPropertyNames.size());
        Assertions.assertTrue(listedPropertyNames.containsAll(PUSH_RULE_FILTERED_PROPERTIES));
    }

    @Test
    void createChildProperties_pushRules_arePersistedAndReadable() throws IOException {
        authWithSuper();

        String ruleName = "it-created-rule";
        String titlePropertyName = PUSH_RULES_PROPERTY + "." + ruleName;
        String endpointPropertyName = titlePropertyName + ".endpoint";
        String typePropertyName = titlePropertyName + ".type";
        String titleValue = "IT created push rule";
        String endpointValue = "http://localhost:8080/domibus/it-created-rule";
        String typeValue = "SEND_SUCCESS";
        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();

        try {
            List<DomibusProperty> createdProperties = domibusPropertyResourceHelper.createChildProperties(
                    PUSH_RULES_PROPERTY,
                    ruleName,
                    buildPushRuleChildValues(titleValue, endpointValue, typeValue),
                    true);

            Assertions.assertEquals(3, createdProperties.size());

            DomibusProperty titleProperty = domibusPropertyResourceHelper.getProperty(titlePropertyName);
            Assertions.assertEquals(titlePropertyName, titleProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), titleProperty.getMetadata().getType());
            Assertions.assertEquals(titleValue, titleProperty.getValue());

            DomibusProperty endpointProperty = domibusPropertyResourceHelper.getProperty(endpointPropertyName);
            Assertions.assertEquals(endpointPropertyName, endpointProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.URI.name(), endpointProperty.getMetadata().getType());
            Assertions.assertEquals(endpointValue, endpointProperty.getValue());

            DomibusProperty typeProperty = domibusPropertyResourceHelper.getProperty(typePropertyName);
            Assertions.assertEquals(typePropertyName, typeProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST.name(), typeProperty.getMetadata().getType());
            Assertions.assertEquals(typeValue, typeProperty.getValue());

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(ruleName);
            filter.setShowDomain(true);

            List<String> listedPropertyNames = domibusPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertTrue(listedPropertyNames.contains(titlePropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(endpointPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(typePropertyName));

            Assertions.assertEquals(titleValue, findPropertyInFile(domain.getCode() + "." + titlePropertyName, propertyFile));
            Assertions.assertEquals(endpointValue, findPropertyInFile(domain.getCode() + "." + endpointPropertyName, propertyFile));
            Assertions.assertEquals(typeValue, findPropertyInFile(domain.getCode() + "." + typePropertyName, propertyFile));
        } finally {
            domibusPropertyResourceHelper.deleteChildProperties(PUSH_RULES_PROPERTY, ruleName, true);
        }
    }

    @Test
    void deleteChildProperties_pushRules_deletesOnlyRequestedGroup() throws IOException {
        authWithSuper();

        String deletedRuleName = "it-deleted-rule";
        String keptRuleName = "it-kept-rule";
        String deletedEndpointPropertyName = PUSH_RULES_PROPERTY + "." + deletedRuleName + ".endpoint";
        String keptEndpointPropertyName = PUSH_RULES_PROPERTY + "." + keptRuleName + ".endpoint";
        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();

        try {
            domibusPropertyResourceHelper.createChildProperties(
                    PUSH_RULES_PROPERTY,
                    deletedRuleName,
                    buildPushRuleChildValues("Deleted rule", "http://localhost:8080/domibus/deleted-rule", "SEND_FAILURE"),
                    true);
            domibusPropertyResourceHelper.createChildProperties(
                    PUSH_RULES_PROPERTY,
                    keptRuleName,
                    buildPushRuleChildValues("Kept rule", "http://localhost:8080/domibus/kept-rule", "SEND_SUCCESS"),
                    true);

            domibusPropertyResourceHelper.deleteChildProperties(PUSH_RULES_PROPERTY, deletedRuleName, true);

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(PUSH_RULES_PROPERTY);
            filter.setShowDomain(true);

            List<String> listedPropertyNames = domibusPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertFalse(listedPropertyNames.contains(deletedEndpointPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptEndpointPropertyName));

            Assertions.assertNull(findPropertyInFile(domain.getCode() + "." + deletedEndpointPropertyName, propertyFile));
            Assertions.assertEquals("http://localhost:8080/domibus/kept-rule", findPropertyInFile(domain.getCode() + "." + keptEndpointPropertyName, propertyFile));
        } finally {
            domibusPropertyResourceHelper.deleteChildProperties(PUSH_RULES_PROPERTY, deletedRuleName, true);
            domibusPropertyResourceHelper.deleteChildProperties(PUSH_RULES_PROPERTY, keptRuleName, true);
        }
    }

    @Test
    void getChildrenPropertyMetadata_pushRules_returnsAllDeclaredChildFields() {
        authWithSuper();

        DomibusPropertyMetadata parentMetadata = globalPropertyMetadataManager.getPropertyMetadata(PUSH_RULES_PROPERTY);
        List<DomibusPropertyMetadata> actualChildMetadata = domibusPropertyResourceHelper.getChildrenPropertyMetadata(PUSH_RULES_PROPERTY);
        List<String> actualChildNames = actualChildMetadata.stream()
                .map(DomibusPropertyMetadata::getName)
                .sorted()
                .toList();

        List<String> expectedChildNames = globalPropertyMetadataManager.getAllProperties().values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isChildProperty)
                .filter(propertyMetadata -> PUSH_RULES_PROPERTY.equals(propertyMetadata.getParentName()))
                .filter(propertyMetadata -> propertyMetadata.getName().contains("["))
                .map(DomibusPropertyMetadata::getName)
                .sorted()
                .toList();

        Assertions.assertEquals(expectedChildNames, actualChildNames);
        Assertions.assertTrue(actualChildNames.contains("wsplugin.push.rules.[ruleName]"));
        Assertions.assertTrue(actualChildNames.contains("wsplugin.push.rules.[ruleName].endpoint"));
        Assertions.assertNotNull(parentMetadata);
        Assertions.assertTrue(parentMetadata.isComposable());
        Assertions.assertTrue(parentMetadata.isWritable());
        Assertions.assertEquals(ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN, parentMetadata.getComposableChildrenPattern());
    }

    @Test
    void globalPropertyMetadataManager_knowsPushRuleProperties() {
        String middleConcreteProperty = RULE_TITLE_PROPERTY;
        String leafConcreteProperty = ENDPOINT_PROPERTY;

        DomibusPropertyMetadata parentMetadata = globalPropertyMetadataManager.getAllProperties().get(PUSH_RULES_PROPERTY);
        DomibusPropertyMetadata middleConcreteMetadata = globalPropertyMetadataManager.getAllProperties().get(middleConcreteProperty);
        DomibusPropertyMetadata leafConcreteMetadata = globalPropertyMetadataManager.getAllProperties().get(leafConcreteProperty);

        Assertions.assertNotNull(parentMetadata);
        Assertions.assertTrue(parentMetadata.isComposable());
        Assertions.assertEquals(PUSH_RULES_PROPERTY, parentMetadata.getName());
        Assertions.assertTrue(parentMetadata.isWritable());

        Assertions.assertNotNull(middleConcreteMetadata);
        Assertions.assertEquals(middleConcreteProperty, middleConcreteMetadata.getName());
        Assertions.assertEquals(PUSH_RULES_PROPERTY, middleConcreteMetadata.getParentName());
        Assertions.assertEquals("all", middleConcreteMetadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), middleConcreteMetadata.getType());
        Assertions.assertTrue(middleConcreteMetadata.isWritable());
        Assertions.assertFalse(middleConcreteMetadata.isComposable());

        Assertions.assertNotNull(leafConcreteMetadata);
        Assertions.assertEquals(leafConcreteProperty, leafConcreteMetadata.getName());
        Assertions.assertEquals(PUSH_RULES_PROPERTY, leafConcreteMetadata.getParentName());
        Assertions.assertEquals("all.endpoint", leafConcreteMetadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.URI.name(), leafConcreteMetadata.getType());
        Assertions.assertTrue(leafConcreteMetadata.isWritable());
        Assertions.assertFalse(leafConcreteMetadata.isComposable());
    }

    private File getPropertyFile() {
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        String configurationFileName = wsPluginPropertyManager.getConfigurationFileName(domain).get();
        String fullName = domibusConfigurationService.getConfigLocation() + File.separator + configurationFileName;
        return new File(fullName);
    }

    private Map<String, String> buildPushRuleChildValues(String titleValue, String endpointValue, String typeValue) {
        Map<String, String> childValues = new LinkedHashMap<>();
        childValues.put("[ruleName]", titleValue);
        childValues.put("endpoint", endpointValue);
        childValues.put("type", typeValue);
        return childValues;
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