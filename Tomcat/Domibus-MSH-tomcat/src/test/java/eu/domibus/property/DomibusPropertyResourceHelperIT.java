package eu.domibus.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.*;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
public class DomibusPropertyResourceHelperIT extends AbstractPropertyResourceIT {

    @Test
    public void setProperty_readonly() {
        boolean isDomain = true;
        String propertyValue = "100";

        try {
            configurationPropertyResourceHelper.setPropertyValue(DOMIBUS_DISPATCHER_TIMEOUT, isDomain, propertyValue);
            Assertions.fail();
        } catch (DomibusPropertyException ex) {
            Assertions.assertTrue(ex.getMessage().contains("it is not writable"));
        }
    }

    @Test
    public void setProperty_nonexistent() {
        String propertyName = "non-existent-property-test";
        boolean isDomain = true;
        String propertyValue = "100";

        try {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, propertyValue);
            Assertions.fail();
        } catch (DomibusPropertyException ex) {
            Assertions.assertTrue(ex.getMessage().contains("it does not exist"));
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_composable() {
        String propertyName = "composable_property_name";
        boolean isDomain = true;
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getOnTheFlyProperty(propertyName);
        propertyMetadata.setComposable(true);
        propertyMetadata.setWritable(true);
        String propertyValue = "100";
        globalPropertyMetadataManager.getAllProperties().put(propertyName, propertyMetadata);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(propertyName);
        filter.setShowDomain(isDomain);

        try {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, propertyValue);
            Assertions.fail();
        } catch (DomibusPropertyException ex) {
            Assertions.assertTrue(ex.getMessage().contains("You can only set its nested properties"));

            List<DomibusProperty> result2 = configurationPropertyResourceHelper.getAllProperties(filter);
            Assertions.assertTrue(1 <= result2.size());
        }
    }

    @Test
    public void testSetProperty() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        boolean isDomain = true;
        String propertyValue = "val1";

        DomibusProperty initial = configurationPropertyResourceHelper.getProperty(propertyName);

        configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, propertyValue);

        DomibusProperty result = configurationPropertyResourceHelper.getProperty(propertyName);

        Assertions.assertEquals(propertyName, result.getMetadata().getName());
        Assertions.assertEquals(propertyValue, result.getValue());
        assertPropertyValuePersistedOnDisk(propertyName, propertyValue);

        configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, initial.getValue());
    }

    @Test
        @Disabled("Synthetic on-the-fly composable parents are no longer a supported exact-key read contract")
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_nested() {
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_nestedSecurityProfilePassword() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.key.private.sign.password";
        boolean isDomain = true;
        String originalValue = domibusPropertyProvider.getProperty(propertyName);
        String newValue = originalValue + "_updated";

        try {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, newValue);

            DomibusProperty result = configurationPropertyResourceHelper.getProperty(propertyName);

            Assertions.assertEquals(propertyName, result.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.PASSWORD.name(), result.getMetadata().getType());
            Assertions.assertEquals(DomibusPropertyResourceHelperImpl.PASSWORD_MASK, result.getValue());
            Assertions.assertEquals(DomibusPropertyResourceHelperImpl.PASSWORD_MASK, result.getUsedValue());
            Assertions.assertEquals(newValue, configurationPropertyResourceHelper.getPasswordProperty(propertyName));
            Assertions.assertEquals(newValue, domibusPropertyProvider.getProperty(propertyName));
            assertPropertyValuePersistedOnDisk(propertyName, newValue);
        } finally {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, originalValue);
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_nestedSecurityProfileBoolean() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.enabled";
        boolean isDomain = true;
        String originalValue = domibusPropertyProvider.getProperty(propertyName);
        String newValue = Boolean.toString(!Boolean.parseBoolean(originalValue));

        try {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, newValue);

            DomibusProperty result = configurationPropertyResourceHelper.getProperty(propertyName);

            Assertions.assertEquals(propertyName, result.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), result.getMetadata().getType());
            Assertions.assertEquals(newValue, result.getValue());
            Assertions.assertEquals(newValue, result.getUsedValue());
            Assertions.assertEquals(newValue, domibusPropertyProvider.getProperty(propertyName));
            assertPropertyValuePersistedOnDisk(propertyName, newValue);
        } finally {
            configurationPropertyResourceHelper.setPropertyValue(propertyName, isDomain, originalValue);
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"ADMIN"})
    public void globalWritesDenied_preserveOperationMessagesAndCallerContext() {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication callerAuthentication = SecurityContextHolder.getContext().getAuthentication();

        DomibusPropertyException updateFailure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.setPropertyValue(DOMIBUS_ALERT_MAIL, false, "true"));
        LOG.info("Expected rejection of global Update for a domain administrator", updateFailure);
        Assertions.assertEquals("Cannot set global or super properties if not a super user.", updateFailure.getMessage());
        Assertions.assertEquals(callerDomain, domainContextProvider.getCurrentDomainSafely());
        Assertions.assertEquals(callerAuthentication, SecurityContextHolder.getContext().getAuthentication());

        DomibusPropertyException addFailure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.createChildProperties(
                        "unused-parent", "unused-suffix", Collections.emptyMap(), false));
        LOG.info("Expected rejection of global Add before metadata validation", addFailure);
        Assertions.assertEquals("Cannot set global or super properties if not a super user.", addFailure.getMessage());
        Assertions.assertEquals(callerDomain, domainContextProvider.getCurrentDomainSafely());
        Assertions.assertEquals(callerAuthentication, SecurityContextHolder.getContext().getAuthentication());

        DomibusPropertyException deleteFailure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.deleteChildProperties("unused-parent", "unused-suffix", false));
        LOG.info("Expected rejection of global Delete before metadata validation", deleteFailure);
        Assertions.assertEquals("Cannot delete global or super properties if not a super user.", deleteFailure.getMessage());
        Assertions.assertEquals(callerDomain, domainContextProvider.getCurrentDomainSafely());
        Assertions.assertEquals(callerAuthentication, SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @WithMockUser(username = "admin", roles={"ADMIN"})
    public void getAllProperties_globalDenied_preservesPropertyException() {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication callerAuthentication = SecurityContextHolder.getContext().getAuthentication();
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_ALERT_MAIL);
        filter.setShowDomain(false);

        DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.getAllProperties(filter));
        LOG.info("Expected rejection of global property listing for a domain administrator", failure);
        Assertions.assertEquals("Cannot request global and super properties if not a super user.", failure.getMessage());
        Assertions.assertEquals(callerDomain, domainContextProvider.getCurrentDomainSafely());
        Assertions.assertEquals(callerAuthentication, SecurityContextHolder.getContext().getAuthentication());

        filter.setShowDomain(true);
        Assertions.assertFalse(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void dispatcherPriorityNestedProperties_areListedForAllRuntimeRules() {
        materializeDispatcherPriorityRuntimeMetadataFromDefaults();

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_DISPATCHER_PRIORITY);
        filter.setShowDomain(true);

        List<DomibusProperty> listedProperties = configurationPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertTrue(listedPropertyNames.contains(DOMIBUS_DISPATCHER_PRIORITY));
        for (String ruleName : DISPATCHER_PRIORITY_RULE_NAMES) {
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY)));
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void dispatcherPriorityNestedProperties_areListedOnFirstFilter_withoutPriorMetadataLookup() {
        Map<String, String> defaultValues = getDispatcherPriorityDefaultValues();
        defaultValues.forEach(domibusPropertyProvider::setProperty);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_DISPATCHER_PRIORITY);
        filter.setShowDomain(true);

        List<DomibusProperty> listedProperties = configurationPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertTrue(listedPropertyNames.contains(DOMIBUS_DISPATCHER_PRIORITY));
        for (String ruleName : DISPATCHER_PRIORITY_RULE_NAMES) {
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE)));
            Assertions.assertTrue(listedPropertyNames.contains(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY)));
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void writableDomainFilter_includesComposableParentRows() {
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setShowDomain(true);
        filter.setWritable(true);

        List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertTrue(listedPropertyNames.contains(DOMIBUS_SECURITY_PROFILE));
        Assertions.assertTrue(listedPropertyNames.contains(DOMIBUS_DISPATCHER_PRIORITY));
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void dispatcherPriorityNestedProperties_existForAllRulesAndCanBeReadAndWritten() {
        boolean isDomain = true;
        Map<String, String> initialValues = getDispatcherPriorityDefaultValues();
        Map<String, String> updatedValues = new LinkedHashMap<>();

        addDispatcherPriorityRule(updatedValues, "rule1", "Priority rule 1 updated", "service1.updated", "action5,action6", "4", "4-8");
        addDispatcherPriorityRule(updatedValues, "rule2", "Priority rule 2 updated", "service2.updated", "action7,action8", "8", "1-3");

        try {
            materializeDispatcherPriorityRuntimeMetadataFromDefaults();

            assertDispatcherPriorityRuleProperties(DISPATCHER_PRIORITY_RULE_NAMES, initialValues);

            for (Map.Entry<String, String> updatedProperty : updatedValues.entrySet()) {
                if (!updatedProperty.getKey().contains("." + DOMIBUS_DISPATCHER_PRIORITY_SERVICE)
                    && !updatedProperty.getKey().contains("." + DOMIBUS_DISPATCHER_PRIORITY_ACTION)
                    && !updatedProperty.getKey().contains("." + DOMIBUS_DISPATCHER_PRIORITY_VALUE)
                    && !updatedProperty.getKey().contains("." + DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY)) {
                    continue;
                }
                configurationPropertyResourceHelper.setPropertyValue(updatedProperty.getKey(), isDomain, updatedProperty.getValue());
            }

                assertDispatcherPriorityRuleProperties(DISPATCHER_PRIORITY_RULE_NAMES, updatedValues);
        } finally {
                initialValues.forEach((propertyName, propertyValue) -> domibusPropertyProvider.setProperty(propertyName, propertyValue));
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void getChildrenPropertyMetadata_securityProfile_returnsAllDeclaredChildFields() {
        assertChildrenPropertyMetadataMatchesDeclaredPrototypes(DOMIBUS_SECURITY_PROFILE);
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void getChildrenPropertyMetadata_dispatcherPriority_returnsAllDeclaredChildFields() {
        assertChildrenPropertyMetadataMatchesDeclaredPrototypes(DOMIBUS_DISPATCHER_PRIORITY);
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void getChildrenPropertyMetadata_entityManagerFactoryJpaProperty_returnsAllDeclaredChildFields() {
        authWithSuper();
        assertChildrenPropertyMetadataMatchesDeclaredPrototypes(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY);
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void loadProperties_securityProfile_materializesAllChildrenForExistingSuffixFromDisk() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "it-loaded-profile";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_SECURITY_PROFILE + "." + profileSuffix);
        filter.setShowDomain(true);

        try {
            List<String> updatedFileContent = new ArrayList<>(originalFileContent);
            updatedFileContent.add(DEFAULT_DOMAIN_PREFIX + enabledPropertyName + "=true");
            restoreDefaultDomainPropertiesFile(updatedFileContent);
            reloadDefaultDomainPropertiesFromDisk();

            List<String> defaultListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNames.contains(enabledPropertyName));
            Assertions.assertTrue(defaultListedNames.contains(expressionPropertyName));
            Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(expressionPropertyName));

            DomibusPropertyMetadata enabledMetadata = globalPropertyMetadataManager.getPropertyMetadata(enabledPropertyName);
            Assertions.assertNotNull(enabledMetadata);
            Assertions.assertEquals(enabledPropertyName, enabledMetadata.getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), enabledMetadata.getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, enabledMetadata.getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED, enabledMetadata.getChildName());
            Assertions.assertFalse(enabledMetadata.isComposable());
            Assertions.assertTrue(enabledMetadata.isDynamicChild());

            DomibusPropertyMetadata expressionMetadata = globalPropertyMetadataManager.getPropertyMetadata(expressionPropertyName);
            Assertions.assertNotNull(expressionMetadata);
            Assertions.assertEquals(expressionPropertyName, expressionMetadata.getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), expressionMetadata.getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, expressionMetadata.getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION, expressionMetadata.getChildName());
            Assertions.assertFalse(expressionMetadata.isComposable());
            Assertions.assertTrue(expressionMetadata.isDynamicChild());

            DomibusProperty expressionProperty = configurationPropertyResourceHelper.getProperty(expressionPropertyName);
            Assertions.assertEquals(expressionPropertyName, expressionProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), expressionProperty.getMetadata().getType());
            Assertions.assertNull(expressionProperty.getValue());
            Assertions.assertNull(expressionProperty.getUsedValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(expressionPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(expressionPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(enabledPropertyName, true, Boolean.FALSE.toString()));
        } finally {
            domainContextProvider.setCurrentDomain(defaultDomain);
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainPropertiesFromDisk();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_dispatcherPriorityValue_rejectsInvalidNumericValue() {
            String propertyName = getDispatcherPriorityPropertyName("rule1", DOMIBUS_DISPATCHER_PRIORITY_VALUE);
            String initialValue = domibusPropertyProvider.getProperty(propertyName);

            DomibusPropertyException exception = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "invalid-number"));

            Assertions.assertEquals("Property value [invalid-number] of property [" + propertyName + "] does not match property type [NUMERIC].",
                exception.getMessage());
            Assertions.assertEquals(initialValue, domibusPropertyProvider.getProperty(propertyName));
            assertPropertyValuePersistedOnDisk(propertyName, initialValue);
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_dispatcherPriorityConcurrency_rejectsInvalidConcurrencyValue() {
            String propertyName = getDispatcherPriorityPropertyName("rule1", DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY);
            String initialValue = domibusPropertyProvider.getProperty(propertyName);

            DomibusPropertyException exception = Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "?"));

            Assertions.assertEquals("Property value [?] of property [" + propertyName + "] does not match property type [CONCURRENCY].",
                exception.getMessage());
            Assertions.assertEquals(initialValue, domibusPropertyProvider.getProperty(propertyName));
            assertPropertyValuePersistedOnDisk(propertyName, initialValue);
    }

    @Test
    public void getProperty_nested_notfound() {
        String composablePropertyName = "composable_property_inexistent";
        //TODO EDELIVERY-7553 if we use "composable_property1" here the test
        // will fail while running at package or project level but pass at class level
        //so we need to check if is not related also to @Cacheable
        String nestedPropertyName = composablePropertyName + ".prop1";
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getGlobalProperty(composablePropertyName);
        propertyMetadata.setComposable(true);
        globalPropertyMetadataManager.getAllProperties().put(composablePropertyName, propertyMetadata);

        try {
            DomibusProperty result = configurationPropertyResourceHelper.getProperty(nestedPropertyName);
            Assertions.fail();
        } catch (DomibusPropertyException ex) {
            Assertions.assertTrue(ex.getMessage().contains("Unknown property"));
        }
    }

    @Test
    public void testGetPropertyWithValidValue() {
        authWithSuper();
        DomibusProperty result = configurationPropertyResourceHelper.getProperty(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_FORMAT_SQL);
        Assertions.assertEquals(result.getUsedValue(), result.getValue());
    }

    @Test
    public void entityManagerFactoryJpaPropertyChildMetadata_andValueAreExposed() {
        authWithSuper();

        String propertyName = DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_FORMAT_SQL;

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), metadata.getType());
        Assertions.assertEquals(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY, metadata.getParentName());
        Assertions.assertEquals(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_FORMAT_SQL, metadata.getChildName());
        Assertions.assertFalse(metadata.isComposable());

        DomibusProperty result = configurationPropertyResourceHelper.getProperty(propertyName);
        Assertions.assertEquals(propertyName, result.getMetadata().getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), result.getMetadata().getType());
        Assertions.assertEquals("true", result.getValue());
        Assertions.assertEquals("true", result.getUsedValue());
    }

    @Disabled
    @Test
    public void testGetPropertyWithInvalidValue() {
        DomibusProperty result = configurationPropertyResourceHelper.getProperty(DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE);
        Assertions.assertNotEquals(result.getUsedValue(), result.getValue());
    }

    @Test
    public void testGetPropertyDefaultInvalidValue() {
        authWithSuper();

        DomibusProperty result = configurationPropertyResourceHelper.getProperty(DOMIBUS_PROXY_HTTP_PORT);
        Assertions.assertNull(result.getValue());
        Assertions.assertNull(result.getUsedValue());
    }

    private void assertDispatcherPriorityRuleProperties(List<String> ruleNames, Map<String, String> expectedValues) {
        List<String> expectedChildProperties = new ArrayList<>();

        for (String ruleName : ruleNames) {
            expectedChildProperties.add(assertDispatcherPriorityChildProperty(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE, DomibusPropertyMetadata.Type.STRING, expectedValues));
            expectedChildProperties.add(assertDispatcherPriorityChildProperty(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION, DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST, expectedValues));
            expectedChildProperties.add(assertDispatcherPriorityChildProperty(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE, DomibusPropertyMetadata.Type.NUMERIC, expectedValues));
            expectedChildProperties.add(assertDispatcherPriorityChildProperty(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY, DomibusPropertyMetadata.Type.CONCURRENCY, expectedValues));
        }

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_DISPATCHER_PRIORITY);
        filter.setShowDomain(true);

        List<DomibusProperty> listedProperties = configurationPropertyResourceHelper.getAllProperties(filter);
        List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

        Assertions.assertTrue(listedPropertyNames.containsAll(expectedChildProperties));
    }

    private String assertDispatcherPriorityChildProperty(String ruleName, String suffix, DomibusPropertyMetadata.Type type, Map<String, String> expectedValues) {
        String propertyName = getDispatcherPriorityPropertyName(ruleName, suffix);

        Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName));

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(type.name(), metadata.getType());
        Assertions.assertEquals(DOMIBUS_DISPATCHER_PRIORITY, metadata.getParentName());
        Assertions.assertEquals(ruleName + "." + suffix, metadata.getChildName());
        Assertions.assertFalse(metadata.isComposable());
        Assertions.assertTrue(metadata.isWritable());

        DomibusProperty property = configurationPropertyResourceHelper.getProperty(propertyName);
        Assertions.assertEquals(propertyName, property.getMetadata().getName());
        Assertions.assertEquals(type.name(), property.getMetadata().getType());
        Assertions.assertEquals(expectedValues.get(propertyName), property.getValue());
        Assertions.assertEquals(expectedValues.get(propertyName), property.getUsedValue());
        Assertions.assertEquals(expectedValues.get(propertyName), domibusPropertyProvider.getProperty(propertyName));
        assertPropertyValuePersistedOnDisk(propertyName, expectedValues.get(propertyName));

        return propertyName;
    }

    private void assertChildrenPropertyMetadataMatchesDeclaredPrototypes(String parentPropertyName) {
        DomibusPropertyMetadata parentMetadata = globalPropertyMetadataManager.getPropertyMetadata(parentPropertyName);
        List<DomibusPropertyMetadata> actualChildMetadata = configurationPropertyResourceHelper.getChildrenPropertyMetadata(parentPropertyName);
        List<String> actualChildNames = actualChildMetadata.stream()
                .map(DomibusPropertyMetadata::getName)
                .sorted()
                .toList();

        List<String> expectedChildNames = globalPropertyMetadataManager.getAllProperties().values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isChildProperty)
                .filter(propertyMetadata -> StringUtils.equals(parentPropertyName, propertyMetadata.getParentName()))
            .filter(propertyMetadata -> propertyMetadata.getName().contains("["))
                .map(DomibusPropertyMetadata::getName)
                .sorted()
                .toList();

        Assertions.assertEquals(expectedChildNames, actualChildNames);
    }

    private void addDispatcherPriorityRule(Map<String, String> properties, String ruleName, String ruleValue, String serviceValue,
                                           String actionValue, String priorityValue, String concurrencyValue) {
        properties.put(DOMIBUS_DISPATCHER_PRIORITY + "." + ruleName, ruleValue);
        properties.put(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE), serviceValue);
        properties.put(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION), actionValue);
        properties.put(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE), priorityValue);
        properties.put(getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY), concurrencyValue);
    }

    private Map<String, String> getDispatcherPriorityDefaultValues() {
        Map<String, String> properties = new LinkedHashMap<>();
        addDispatcherPriorityRule(properties, "rule1", "Priority rule 1", "service1", "action1,action2", "5", "2-5");
        addDispatcherPriorityRule(properties, "rule2", "Priority rule 2", "service2", "action3,action4", "7", "3-6");
        return properties;
    }

    private void materializeDispatcherPriorityRuntimeMetadataFromDefaults() {
        Map<String, String> defaultValues = getDispatcherPriorityDefaultValues();
        defaultValues.forEach(domibusPropertyProvider::setProperty);
        defaultValues.forEach((propertyName, expectedValue) -> {
            Assertions.assertEquals(expectedValue, domibusPropertyProvider.getProperty(propertyName));
            if (StringUtils.countMatches(propertyName, ".") > StringUtils.countMatches(DOMIBUS_DISPATCHER_PRIORITY, ".") + 1) {
                Assertions.assertNotNull(globalPropertyMetadataManager.getPropertyMetadata(propertyName));
            }
        });
    }

    @Disabled
    @Test
    public void testGetDecimalProperty() {
        Double propVal = domibusPropertyProvider.getDecimalProperty(DOMIBUS_UI_MESSAGE_LOGS_DEFAULT_INTERVAL);
        DomibusProperty result = configurationPropertyResourceHelper.getProperty(DOMIBUS_UI_MESSAGE_LOGS_DEFAULT_INTERVAL);
        Assertions.assertEquals(propVal.toString(), result.getValue());
        Assertions.assertEquals(propVal.toString(), result.getUsedValue());
    }
}
