package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Service
public class DomibusPropertyResourceHelperIT extends AbstractTomcatTestIT {

    private static final String DEFAULT_DOMAIN_PREFIX = "default.";
    private static final String DEFAULT_DOMAIN_PROPERTIES_RESOURCE = "domains/default/default-domibus.properties";
    private static final List<String> DISPATCHER_PRIORITY_RULE_NAMES = List.of("rule1", "rule2");

    @Autowired
    DomibusPropertyResourceHelperImpl configurationPropertyResourceHelper;

    @Autowired
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private DomibusConfigurationService domibusConfigurationService;

    @Autowired
    private DomainContextProvider domainContextProvider;

    @BeforeAll
    public static void setUp() {
        Locale.setDefault(Locale.ROOT);
    }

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

    /**
     * tests adding a nested property: checking that it is added with the correct name
     */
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
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_securityProfile_arePersistedAndReadable() {
        String profileSuffix = "it-created-profile-readable";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> childPropertyValues = new LinkedHashMap<>();
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");

        try {
            List<DomibusProperty> createdProperties = configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    childPropertyValues,
                    true);

            Assertions.assertEquals(2, createdProperties.size());

            DomibusProperty enabledProperty = configurationPropertyResourceHelper.getProperty(enabledPropertyName);
            Assertions.assertEquals(enabledPropertyName, enabledProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), enabledProperty.getMetadata().getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, enabledProperty.getMetadata().getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED, enabledProperty.getMetadata().getChildName());
            Assertions.assertEquals(Boolean.TRUE.toString(), enabledProperty.getValue());
            Assertions.assertEquals(Boolean.TRUE.toString(), enabledProperty.getUsedValue());
            Assertions.assertEquals(Boolean.TRUE.toString(), domibusPropertyProvider.getProperty(enabledPropertyName));
            assertPropertyValuePersistedOnDisk(enabledPropertyName, Boolean.TRUE.toString());

            DomibusProperty orderProperty = configurationPropertyResourceHelper.getProperty(orderPropertyName);
            Assertions.assertEquals(orderPropertyName, orderProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.NUMERIC.name(), orderProperty.getMetadata().getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, orderProperty.getMetadata().getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER, orderProperty.getMetadata().getChildName());
            Assertions.assertEquals("17", orderProperty.getValue());
            Assertions.assertEquals("17", orderProperty.getUsedValue());
            Assertions.assertEquals("17", domibusPropertyProvider.getProperty(orderPropertyName));
            assertPropertyValuePersistedOnDisk(orderPropertyName, "17");

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(profileSuffix);
            filter.setShowDomain(true);

            List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertTrue(listedPropertyNames.contains(enabledPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(orderPropertyName));

            DomibusProperty expressionProperty = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .filter(property -> expressionPropertyName.equals(property.getMetadata().getName()))
                    .findFirst()
                    .orElseThrow();

            Assertions.assertNull(expressionProperty.getValue());
            Assertions.assertNull(expressionProperty.getUsedValue());

            configurationPropertyResourceHelper.setPropertyValue(expressionPropertyName, true, "profile-expression");

            DomibusProperty updatedExpressionProperty = configurationPropertyResourceHelper.getProperty(expressionPropertyName);
            Assertions.assertEquals("profile-expression", updatedExpressionProperty.getValue());
            Assertions.assertEquals("profile-expression", updatedExpressionProperty.getUsedValue());
            assertPropertyValuePersistedOnDisk(expressionPropertyName, "profile-expression");
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void deleteChildProperties_securityProfile_deletesOnlyRequestedGroup() {
        String deletedProfileSuffix = "it-deleted-profile";
        String keptProfileSuffix = "it-kept-profile";
        String deletedEnabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + deletedProfileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String deletedOrderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + deletedProfileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String keptEnabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + keptProfileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String keptOrderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + keptProfileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> deletedChildPropertyValues = new LinkedHashMap<>();
        deletedChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
        deletedChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "13");

        Map<String, String> keptChildPropertyValues = new LinkedHashMap<>();
        keptChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.FALSE.toString());
        keptChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "27");

        try {
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, deletedProfileSuffix, deletedChildPropertyValues, true);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, keptProfileSuffix, keptChildPropertyValues, true);

            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, deletedProfileSuffix, true);

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(DOMIBUS_SECURITY_PROFILE);
            filter.setShowDomain(true);

            List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertFalse(listedPropertyNames.contains(deletedEnabledPropertyName));
            Assertions.assertFalse(listedPropertyNames.contains(deletedOrderPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptEnabledPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptOrderPropertyName));

            Assertions.assertNull(domibusPropertyProvider.getProperty(deletedEnabledPropertyName));
            Assertions.assertNull(domibusPropertyProvider.getProperty(deletedOrderPropertyName));
            Assertions.assertEquals(Boolean.FALSE.toString(), domibusPropertyProvider.getProperty(keptEnabledPropertyName));
            Assertions.assertEquals("27", domibusPropertyProvider.getProperty(keptOrderPropertyName));

            assertPropertyMissingOnDisk(deletedEnabledPropertyName);
            assertPropertyMissingOnDisk(deletedOrderPropertyName);
            assertPropertyValuePersistedOnDisk(keptEnabledPropertyName, Boolean.FALSE.toString());
            assertPropertyValuePersistedOnDisk(keptOrderPropertyName, "27");
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_dispatcherPriority_arePersistedAndReadable() {
        String ruleName = "it-created-rule-readable";
        String servicePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String actionPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION);
        String valuePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        String concurrencyPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY);
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> childPropertyValues = new LinkedHashMap<>();
        childPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.created");
        childPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "9");

        try {
            List<DomibusProperty> createdProperties = configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_DISPATCHER_PRIORITY,
                    ruleName,
                    childPropertyValues,
                    true);

            Assertions.assertEquals(2, createdProperties.size());

            assertDispatcherPriorityCreatedProperty(servicePropertyName, DomibusPropertyMetadata.Type.STRING, ruleName + "." + DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.created");
            assertDispatcherPriorityCreatedProperty(valuePropertyName, DomibusPropertyMetadata.Type.NUMERIC, ruleName + "." + DOMIBUS_DISPATCHER_PRIORITY_VALUE, "9");

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(ruleName);
            filter.setShowDomain(true);

            List<DomibusProperty> listedProperties = configurationPropertyResourceHelper.getAllProperties(filter);
            List<String> listedPropertyNames = listedProperties.stream()
                .map(property -> property.getMetadata().getName())
                .toList();

            Assertions.assertTrue(listedPropertyNames.contains(servicePropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(actionPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(valuePropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(concurrencyPropertyName));

            DomibusProperty missingActionProperty = listedProperties.stream()
                .filter(property -> actionPropertyName.equals(property.getMetadata().getName()))
                .findFirst()
                .orElseThrow();
            DomibusProperty missingConcurrencyProperty = listedProperties.stream()
                .filter(property -> concurrencyPropertyName.equals(property.getMetadata().getName()))
                .findFirst()
                .orElseThrow();

            Assertions.assertNull(missingActionProperty.getValue());
            Assertions.assertNull(missingActionProperty.getUsedValue());
            Assertions.assertNull(missingConcurrencyProperty.getValue());
            Assertions.assertNull(missingConcurrencyProperty.getUsedValue());

            configurationPropertyResourceHelper.setPropertyValue(actionPropertyName, true, "action.created");
            configurationPropertyResourceHelper.setPropertyValue(concurrencyPropertyName, true, "2-4");

            assertDispatcherPriorityCreatedProperty(actionPropertyName, DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST, ruleName + "." + DOMIBUS_DISPATCHER_PRIORITY_ACTION, "action.created");
            assertDispatcherPriorityCreatedProperty(concurrencyPropertyName, DomibusPropertyMetadata.Type.CONCURRENCY, ruleName + "." + DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY, "2-4");
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void deleteChildProperties_dispatcherPriority_deletesOnlyRequestedGroup() {
        String deletedRuleName = "it-deleted-rule";
        String keptRuleName = "it-kept-rule";
        String deletedServicePropertyName = getDispatcherPriorityPropertyName(deletedRuleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String deletedValuePropertyName = getDispatcherPriorityPropertyName(deletedRuleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        String keptServicePropertyName = getDispatcherPriorityPropertyName(keptRuleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String keptValuePropertyName = getDispatcherPriorityPropertyName(keptRuleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> deletedChildPropertyValues = new LinkedHashMap<>();
        deletedChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.deleted");
        deletedChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "9");

        Map<String, String> keptChildPropertyValues = new LinkedHashMap<>();
        keptChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.kept");
        keptChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "7");

        try {
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_DISPATCHER_PRIORITY, deletedRuleName, deletedChildPropertyValues, true);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_DISPATCHER_PRIORITY, keptRuleName, keptChildPropertyValues, true);

            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_DISPATCHER_PRIORITY, deletedRuleName, true);

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName("it-");
            filter.setShowDomain(true);

            List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertFalse(listedPropertyNames.contains(deletedServicePropertyName));
            Assertions.assertFalse(listedPropertyNames.contains(deletedValuePropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptServicePropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptValuePropertyName));

            Assertions.assertNull(domibusPropertyProvider.getProperty(deletedServicePropertyName));
            Assertions.assertNull(domibusPropertyProvider.getProperty(deletedValuePropertyName));
            Assertions.assertEquals("service.kept", domibusPropertyProvider.getProperty(keptServicePropertyName));
            Assertions.assertEquals("7", domibusPropertyProvider.getProperty(keptValuePropertyName));

            assertPropertyMissingOnDisk(deletedServicePropertyName);
            assertPropertyMissingOnDisk(deletedValuePropertyName);
            assertPropertyValuePersistedOnDisk(keptServicePropertyName, "service.kept");
            assertPropertyValuePersistedOnDisk(keptValuePropertyName, "7");
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_directLeafTemplateParents_arePersistedAndReadable() {
        authWithSuper();

        assertDirectLeafChildCreatedAndReadable(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, "it-created-mpc", "5", true, DomibusPropertyMetadata.Type.NUMERIC);
        assertDirectLeafChildCreatedAndReadable(DOMIBUS_PROPERTY_VAULT_PROPERTY, "it-created-vault-key", "managedValue", true, DomibusPropertyMetadata.Type.STRING);
        assertDirectLeafChildCreatedAndReadable(DOMIBUS_ALERT_MAIL, "it.created.mail.setting", "mailValue", true, DomibusPropertyMetadata.Type.STRING);
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void deleteChildProperties_directLeafTemplateParents_deleteOnlyRequestedSuffix() {
        authWithSuper();

        assertDirectLeafChildDeletedForParent(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, "it-deleted-mpc", "3", "it-kept-mpc", "7", true);
        assertDirectLeafChildDeletedForParent(DOMIBUS_PROPERTY_VAULT_PROPERTY, "it-deleted-vault-key", "deletedManagedValue", "it-kept-vault-key", "keptManagedValue", true);
        assertDirectLeafChildDeletedForParent(DOMIBUS_ALERT_MAIL, "it.deleted.mail.setting", "deletedMailValue", "it.kept.mail.setting", "keptMailValue", true);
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
    public void createChildProperties_securityProfile_materializesAllChildrenForCreatedSuffix() {
        String profileSuffix = "it-created-profile-materialized";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        try {
            configurationPropertyResourceHelper.setPropertyValue(enabledPropertyName, true, Boolean.FALSE.toString());
            configurationPropertyResourceHelper.setPropertyValue(orderPropertyName, true, "17");

            Assertions.assertNotNull(globalPropertyMetadataManager.getPropertyMetadata(enabledPropertyName));
            Assertions.assertNotNull(globalPropertyMetadataManager.getPropertyMetadata(orderPropertyName));

            DomibusProperty expressionProperty = configurationPropertyResourceHelper.getProperty(expressionPropertyName);
            Assertions.assertEquals(expressionPropertyName, expressionProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), expressionProperty.getMetadata().getType());
            Assertions.assertNull(expressionProperty.getValue());
            Assertions.assertNull(expressionProperty.getUsedValue());
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainPropertiesFromDisk();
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
        String profileSuffix = "it-loaded-profile";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        try {
            List<String> updatedFileContent = new ArrayList<>(originalFileContent);
            updatedFileContent.add(DEFAULT_DOMAIN_PREFIX + enabledPropertyName + "=true");
            restoreDefaultDomainPropertiesFile(updatedFileContent);
            reloadDefaultDomainPropertiesFromDisk();

            DomibusPropertyMetadata enabledMetadata = globalPropertyMetadataManager.getPropertyMetadata(enabledPropertyName);
            Assertions.assertNotNull(enabledMetadata);
            Assertions.assertEquals(enabledPropertyName, enabledMetadata.getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), enabledMetadata.getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, enabledMetadata.getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED, enabledMetadata.getChildName());
            Assertions.assertFalse(enabledMetadata.isComposable());

            DomibusPropertyMetadata expressionMetadata = globalPropertyMetadataManager.getPropertyMetadata(expressionPropertyName);
            Assertions.assertNotNull(expressionMetadata);
            Assertions.assertEquals(expressionPropertyName, expressionMetadata.getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), expressionMetadata.getType());
            Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, expressionMetadata.getParentName());
            Assertions.assertEquals(profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION, expressionMetadata.getChildName());
            Assertions.assertFalse(expressionMetadata.isComposable());

            DomibusProperty expressionProperty = configurationPropertyResourceHelper.getProperty(expressionPropertyName);
            Assertions.assertEquals(expressionPropertyName, expressionProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), expressionProperty.getMetadata().getType());
            Assertions.assertNull(expressionProperty.getValue());
            Assertions.assertNull(expressionProperty.getUsedValue());
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainPropertiesFromDisk();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_dispatcherPriority_materializesAllChildrenForCreatedRule() {
        String ruleName = "it-created-rule-materialized";
        String servicePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String actionPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION);
        String valuePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        String concurrencyPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY);
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        try {
            configurationPropertyResourceHelper.setPropertyValue(servicePropertyName, true, "service.created");
            configurationPropertyResourceHelper.setPropertyValue(valuePropertyName, true, "9");

            Assertions.assertNotNull(globalPropertyMetadataManager.getPropertyMetadata(servicePropertyName));
            Assertions.assertNotNull(globalPropertyMetadataManager.getPropertyMetadata(valuePropertyName));

            DomibusProperty actionProperty = configurationPropertyResourceHelper.getProperty(actionPropertyName);
            Assertions.assertEquals(actionPropertyName, actionProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST.name(), actionProperty.getMetadata().getType());
            Assertions.assertNull(actionProperty.getValue());
            Assertions.assertNull(actionProperty.getUsedValue());

            DomibusProperty concurrencyProperty = configurationPropertyResourceHelper.getProperty(concurrencyPropertyName);
            Assertions.assertEquals(concurrencyPropertyName, concurrencyProperty.getMetadata().getName());
            Assertions.assertEquals(DomibusPropertyMetadata.Type.CONCURRENCY.name(), concurrencyProperty.getMetadata().getType());
            Assertions.assertNull(concurrencyProperty.getValue());
            Assertions.assertNull(concurrencyProperty.getUsedValue());
        } finally {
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

    private void assertDispatcherPriorityCreatedProperty(String propertyName, DomibusPropertyMetadata.Type type,
                                                         String expectedChildName, String expectedValue) {
        DomibusProperty property = configurationPropertyResourceHelper.getProperty(propertyName);
        Assertions.assertEquals(propertyName, property.getMetadata().getName());
        Assertions.assertEquals(type.name(), property.getMetadata().getType());
        Assertions.assertEquals(DOMIBUS_DISPATCHER_PRIORITY, property.getMetadata().getParentName());
        Assertions.assertEquals(expectedChildName, property.getMetadata().getChildName());
        Assertions.assertEquals(expectedValue, property.getValue());
        Assertions.assertEquals(expectedValue, property.getUsedValue());
        Assertions.assertEquals(expectedValue, domibusPropertyProvider.getProperty(propertyName));
        assertPropertyValuePersistedOnDisk(propertyName, expectedValue);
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
                .filter(propertyMetadata -> parentMetadata.getComposableChildrenPattern() == ComposableChildrenPattern.DIRECT_CHILDREN
                || propertyMetadata.getName().contains("["))
                .map(DomibusPropertyMetadata::getName)
                .sorted()
                .toList();

        Assertions.assertEquals(expectedChildNames, actualChildNames);
    }

    private void assertDirectLeafChildCreatedAndReadable(String parentPropertyName,
                                                         String suffix,
                                                         String expectedValue,
                                                         boolean isDomain,
                                                         DomibusPropertyMetadata.Type expectedType) {
        String concretePropertyName = parentPropertyName + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(parentPropertyName);

        try {
            List<DomibusProperty> createdProperties = configurationPropertyResourceHelper.createChildProperties(
                    parentPropertyName,
                    suffix,
                    Map.of(templateChildInputName, expectedValue),
                    isDomain);

            Assertions.assertEquals(1, createdProperties.size());

            DomibusProperty createdProperty = configurationPropertyResourceHelper.getProperty(concretePropertyName);
            Assertions.assertEquals(concretePropertyName, createdProperty.getMetadata().getName());
            Assertions.assertEquals(expectedType.name(), createdProperty.getMetadata().getType());
            Assertions.assertEquals(parentPropertyName, createdProperty.getMetadata().getParentName());
            Assertions.assertEquals(suffix, createdProperty.getMetadata().getChildName());
            Assertions.assertEquals(expectedValue, createdProperty.getValue());
            Assertions.assertEquals(expectedValue, createdProperty.getUsedValue());
            Assertions.assertEquals(expectedValue, domibusPropertyProvider.getProperty(concretePropertyName));

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(parentPropertyName);
            filter.setShowDomain(isDomain);

            List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertTrue(listedPropertyNames.contains(concretePropertyName));
            if (isDomain) {
                assertPropertyValuePersistedOnDisk(concretePropertyName, expectedValue);
            }
        } finally {
            configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, suffix, isDomain);
        }
    }

    private void assertDirectLeafChildDeletedForParent(String parentPropertyName,
                                                       String deletedSuffix,
                                                       String deletedValue,
                                                       String keptSuffix,
                                                       String keptValue,
                                                       boolean isDomain) {
        String templateChildInputName = getTemplateChildInputName(parentPropertyName);
        String deletedPropertyName = parentPropertyName + "." + deletedSuffix;
        String keptPropertyName = parentPropertyName + "." + keptSuffix;

        try {
            configurationPropertyResourceHelper.createChildProperties(parentPropertyName, deletedSuffix, Map.of(templateChildInputName, deletedValue), isDomain);
            configurationPropertyResourceHelper.createChildProperties(parentPropertyName, keptSuffix, Map.of(templateChildInputName, keptValue), isDomain);

            configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, deletedSuffix, isDomain);

            DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
            filter.setName(parentPropertyName);
            filter.setShowDomain(isDomain);

            List<String> listedPropertyNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();

            Assertions.assertFalse(listedPropertyNames.contains(deletedPropertyName));
            Assertions.assertTrue(listedPropertyNames.contains(keptPropertyName));

            Assertions.assertNull(domibusPropertyProvider.getProperty(deletedPropertyName));
            Assertions.assertEquals(keptValue, domibusPropertyProvider.getProperty(keptPropertyName));

            if (isDomain) {
                assertPropertyMissingOnDisk(deletedPropertyName);
                assertPropertyValuePersistedOnDisk(keptPropertyName, keptValue);
            }
        } finally {
            configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, deletedSuffix, isDomain);
            configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, keptSuffix, isDomain);
        }
    }

    private String getTemplateChildInputName(String parentPropertyName) {
        return configurationPropertyResourceHelper.getChildrenPropertyMetadata(parentPropertyName).stream()
                .map(DomibusPropertyMetadata::getChildName)
                .filter(Objects::nonNull)
                .filter(childName -> childName.contains("["))
                .findFirst()
                .orElseThrow();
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

    private String getDispatcherPriorityPropertyName(String ruleName, String suffix) {
        return DOMIBUS_DISPATCHER_PRIORITY + "." + ruleName + "." + suffix;
    }

    private void reloadDefaultDomainProperties() {
        domibusPropertyProvider.loadProperties(domainContextProvider.getCurrentDomain());
    }

    private void reloadDefaultDomainPropertiesFromDisk() {
        domibusPropertyProvider.removeProperties(domainContextProvider.getCurrentDomain());
        domibusPropertyProvider.loadProperties(domainContextProvider.getCurrentDomain());
    }

    private Path getDefaultDomainPropertiesPath() {
        return Paths.get(domibusConfigurationService.getConfigLocation(), DEFAULT_DOMAIN_PROPERTIES_RESOURCE);
    }

    private void assertPropertyValuePersistedOnDisk(String propertyName, String expectedValue) {
        Properties properties = loadDefaultDomainPropertiesFromDisk();
        String actualValue = properties.getProperty(DEFAULT_DOMAIN_PREFIX + propertyName);
        Assertions.assertEquals(expectedValue, actualValue);
    }

    private void assertPropertyMissingOnDisk(String propertyName) {
        Properties properties = loadDefaultDomainPropertiesFromDisk();
        Assertions.assertNull(properties.getProperty(DEFAULT_DOMAIN_PREFIX + propertyName));
    }

    private Properties loadDefaultDomainPropertiesFromDisk() {
        Properties properties = new Properties();
        try (InputStream inputStream = Files.newInputStream(getDefaultDomainPropertiesPath())) {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read domain properties from disk", e);
        }
        return properties;
    }

    private List<String> readDefaultDomainPropertiesFileLines() {
        try {
            return Files.readAllLines(getDefaultDomainPropertiesFile().toPath());
        } catch (IOException e) {
            throw new IllegalStateException("Could not snapshot domain properties from disk", e);
        }
    }

    private void restoreDefaultDomainPropertiesFile(List<String> originalFileContent) {
        try {
            Files.write(getDefaultDomainPropertiesFile().toPath(), originalFileContent);
            Domain currentDomain = domainContextProvider.getCurrentDomainSafely();
            domibusPropertyProvider.removeProperties(currentDomain);
            domibusPropertyProvider.loadProperties(currentDomain);
        } catch (IOException e) {
            throw new IllegalStateException("Could not restore domain properties on disk", e);
        }
    }

    private File getDefaultDomainPropertiesFile() {
        String configurationFileName = domibusConfigurationService.getConfigurationFileName(domainContextProvider.getCurrentDomainSafely());
        Path fullName = Paths.get(domibusConfigurationService.getConfigLocation(), configurationFileName);
        return fullName.toFile();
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
