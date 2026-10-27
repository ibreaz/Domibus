package eu.domibus.property;

import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.*;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

public class ComposablePropertyLifecycleIT extends AbstractPropertyResourceIT {

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_securityProfile_arePersistedAndReadable() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "it-created-profile-readable";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        String signPasswordPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD;
        String decryptPasswordPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD;
        String signPassword = "it-sign-secret";
        String decryptPassword = "it-decrypt-secret";
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> childPropertyValues = new LinkedHashMap<>();
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD, signPassword);
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD, decryptPassword);

        try {
            propertyChangeManager.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "true", true);
            propertyChangeManager.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES,
                    signPasswordPropertyName + "," + decryptPasswordPropertyName, true);

            List<DomibusProperty> createdProperties = configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    childPropertyValues,
                    true);

            Assertions.assertEquals(4, createdProperties.size());

            Properties persistedProperties = loadDefaultDomainPropertiesFromDisk();
            String persistedSignPassword = persistedProperties.getProperty(DEFAULT_DOMAIN_PREFIX + signPasswordPropertyName);
            String persistedDecryptPassword = persistedProperties.getProperty(DEFAULT_DOMAIN_PREFIX + decryptPasswordPropertyName);
            Assertions.assertTrue(StringUtils.startsWith(persistedSignPassword, "ENC("),
                    "The newly created SIGN password must be encrypted on disk");
            Assertions.assertTrue(StringUtils.startsWith(persistedDecryptPassword, "ENC("),
                    "The newly created DECRYPT password must be encrypted on disk");
            Assertions.assertEquals(signPassword, configurationPropertyResourceHelper.getPasswordProperty(signPasswordPropertyName));
            Assertions.assertEquals(decryptPassword, configurationPropertyResourceHelper.getPasswordProperty(decryptPasswordPropertyName));
            Assertions.assertEquals(DomibusPropertyResourceHelperImpl.PASSWORD_MASK,
                    configurationPropertyResourceHelper.getProperty(signPasswordPropertyName).getValue());
            Assertions.assertEquals(DomibusPropertyResourceHelperImpl.PASSWORD_MASK,
                    configurationPropertyResourceHelper.getProperty(decryptPasswordPropertyName).getValue());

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

            reloadDefaultDomainPropertiesFromDisk();
            Assertions.assertEquals(signPassword, configurationPropertyResourceHelper.getPasswordProperty(signPasswordPropertyName));
            Assertions.assertEquals(decryptPassword, configurationPropertyResourceHelper.getPasswordProperty(decryptPasswordPropertyName));
        } finally {
            restoreDefaultDomainPropertiesFile(originalFileContent);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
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
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createAndDeleteChildProperties_securityProfile_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "admin1";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> originalRedFileContent = readDomainPropertiesFileLines(RED_DOMAIN);

        Map<String, String> defaultChildPropertyValues = new LinkedHashMap<>();
        defaultChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
        defaultChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_SECURITY_PROFILE + "." + profileSuffix);
        filter.setShowDomain(true);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    defaultChildPropertyValues,
                    true);

            assertDomainPropertyValuePersistedOnDisk(defaultDomain, enabledPropertyName, Boolean.TRUE.toString());
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, orderPropertyName, "17");
            assertDomainPropertyMissingOnDisk(defaultDomain, expressionPropertyName);

            List<String> defaultListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNames.contains(enabledPropertyName));
            Assertions.assertTrue(defaultListedNames.contains(orderPropertyName));
            Assertions.assertTrue(defaultListedNames.contains(expressionPropertyName));
            Assertions.assertNull(configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, orderPropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, expressionPropertyName);

            List<String> redListedNamesAfterDefaultCreate = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(redListedNamesAfterDefaultCreate.isEmpty(),
                    () -> "Expected no child properties for [" + profileSuffix + "] on red domain after creating on default domain, but found: " + redListedNamesAfterDefaultCreate);
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(enabledPropertyName, true, Boolean.FALSE.toString()));

            Map<String, String> redChildPropertyValues = new LinkedHashMap<>();
            redChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.FALSE.toString());
            redChildPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "23");
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    redChildPropertyValues,
                    true);
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledPropertyName, Boolean.FALSE.toString());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, orderPropertyName, "23");

            domainContextProvider.setCurrentDomain(defaultDomain);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);

            assertDomainPropertyMissingOnDisk(defaultDomain, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderPropertyName);
            List<String> defaultListedNamesAfterDefaultDelete = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNamesAfterDefaultDelete.isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(enabledPropertyName, true, Boolean.TRUE.toString()));

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            List<String> redListedNamesAfterDefaultDelete = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(redListedNamesAfterDefaultDelete.contains(enabledPropertyName),
                    () -> "Expected child properties for [" + profileSuffix + "] on red domain to remain after deleting on default domain, but found: " + redListedNamesAfterDefaultDelete);
            Assertions.assertTrue(redListedNamesAfterDefaultDelete.contains(orderPropertyName));
            Assertions.assertTrue(redListedNamesAfterDefaultDelete.contains(expressionPropertyName));
            Assertions.assertEquals(Boolean.FALSE.toString(), configurationPropertyResourceHelper.getProperty(enabledPropertyName).getValue());
            Assertions.assertEquals("23", configurationPropertyResourceHelper.getProperty(orderPropertyName).getValue());

            configurationPropertyResourceHelper.setPropertyValue(expressionPropertyName, true, "red-expression");
            Assertions.assertEquals("red-expression", configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, expressionPropertyName, "red-expression");

            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(enabledPropertyName));
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, orderPropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, expressionPropertyName);
        } finally {
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            restoreDomainPropertiesFile(RED_DOMAIN, originalRedFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createAndDeleteChildProperties_directLeafTemplate_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String mpcSuffix = "mpc-admin1";
        String concretePropertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + mpcSuffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> originalRedFileContent = readDomainPropertiesFileLines(RED_DOMAIN);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(concretePropertyName);
        filter.setShowDomain(true);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
                    mpcSuffix,
                    Map.of(templateChildInputName, "5"),
                    true);

            assertDomainPropertyValuePersistedOnDisk(defaultDomain, concretePropertyName, "5");
            Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(concretePropertyName).getValue());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
                            mpcSuffix,
                            Map.of(templateChildInputName, "99"),
                            true));
            Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(concretePropertyName).getValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, concretePropertyName);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(concretePropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(concretePropertyName, true, "8"));

            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
                    mpcSuffix,
                    Map.of(templateChildInputName, "9"),
                    true);
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, concretePropertyName, "9");

            domainContextProvider.setCurrentDomain(defaultDomain);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, mpcSuffix, true);
            assertDomainPropertyMissingOnDisk(defaultDomain, concretePropertyName);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(concretePropertyName));

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertEquals(1, configurationPropertyResourceHelper.getAllProperties(filter).size());
            Assertions.assertEquals("9", configurationPropertyResourceHelper.getProperty(concretePropertyName).getValue());
        } finally {
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            restoreDomainPropertiesFile(RED_DOMAIN, originalRedFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createAndDeleteChildProperties_dispatcherPriority_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String ruleName = "rule-admin1";
        String servicePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String actionPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION);
        String valuePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        String concurrencyPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY);
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> originalRedFileContent = readDomainPropertiesFileLines(RED_DOMAIN);

        Map<String, String> defaultChildPropertyValues = new LinkedHashMap<>();
        defaultChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.default");
        defaultChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "8");

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_DISPATCHER_PRIORITY + "." + ruleName);
        filter.setShowDomain(true);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_DISPATCHER_PRIORITY,
                    ruleName,
                    defaultChildPropertyValues,
                    true);

            assertDomainPropertyValuePersistedOnDisk(defaultDomain, servicePropertyName, "service.default");
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, valuePropertyName, "8");
            assertDomainPropertyMissingOnDisk(defaultDomain, actionPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, concurrencyPropertyName);
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_DISPATCHER_PRIORITY,
                            ruleName,
                            Map.of(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.overwritten"),
                            true));
            Assertions.assertEquals("service.default", configurationPropertyResourceHelper.getProperty(servicePropertyName).getValue());

            List<String> defaultListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNames.containsAll(List.of(
                    servicePropertyName, actionPropertyName, valuePropertyName, concurrencyPropertyName)));
            Assertions.assertNull(configurationPropertyResourceHelper.getProperty(actionPropertyName).getValue());

            configurationPropertyResourceHelper.setPropertyValue(actionPropertyName, true, "action.default");
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, actionPropertyName, "action.default");

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, servicePropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, actionPropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, valuePropertyName);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, concurrencyPropertyName);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(servicePropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(concurrencyPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(servicePropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(concurrencyPropertyName, true, "1-3"));

            Map<String, String> redChildPropertyValues = new LinkedHashMap<>();
            redChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.red");
            redChildPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "4");
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_DISPATCHER_PRIORITY,
                    ruleName,
                    redChildPropertyValues,
                    true);

            domainContextProvider.setCurrentDomain(defaultDomain);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_DISPATCHER_PRIORITY, ruleName, true);
            assertDomainPropertyMissingOnDisk(defaultDomain, servicePropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, actionPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, valuePropertyName);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(servicePropertyName));

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            List<String> redListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(redListedNames.containsAll(List.of(
                    servicePropertyName, actionPropertyName, valuePropertyName, concurrencyPropertyName)));
            Assertions.assertEquals("service.red", configurationPropertyResourceHelper.getProperty(servicePropertyName).getValue());
            Assertions.assertEquals("4", configurationPropertyResourceHelper.getProperty(valuePropertyName).getValue());

            configurationPropertyResourceHelper.setPropertyValue(concurrencyPropertyName, true, "1-3");
            Assertions.assertEquals("1-3", configurationPropertyResourceHelper.getProperty(concurrencyPropertyName).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, concurrencyPropertyName, "1-3");
        } finally {
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            restoreDomainPropertiesFile(RED_DOMAIN, originalRedFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_invalidChildValueOrKey_isAtomicAndPersistsNothing() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "it-invalid-atomic-profile";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(DOMIBUS_SECURITY_PROFILE + "." + profileSuffix);
        filter.setShowDomain(true);

        try {
            Map<String, String> invalidValuePayload = new LinkedHashMap<>();
            invalidValuePayload.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
            invalidValuePayload.put(DOMIBUS_SECURITY_PROFILE_ORDER, "not-a-number");

            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_SECURITY_PROFILE,
                            profileSuffix,
                            invalidValuePayload,
                            true));

            assertDomainPropertyMissingOnDisk(defaultDomain, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderPropertyName);
            Assertions.assertNull(domibusPropertyProvider.getProperty(enabledPropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(expressionPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.getProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(enabledPropertyName, true, Boolean.FALSE.toString()));

            Map<String, String> unknownKeyPayload = new LinkedHashMap<>();
            unknownKeyPayload.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString());
            unknownKeyPayload.put("unknown.child.key", "val");

            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_SECURITY_PROFILE,
                            profileSuffix,
                            unknownKeyPayload,
                            true));

            assertDomainPropertyMissingOnDisk(defaultDomain, enabledPropertyName);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
        } finally {
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void deleteDirectLeaf_preservesLongerKey(boolean clusterCommand, boolean otherDomain) {
        authWithSuper();
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        Domain keptDomain = otherDomain ? RED_DOMAIN : defaultDomain;
        String suffix = "it-leaf-prefix";
        String keptSuffix = suffix + ".child";
        String propertyName = DOMIBUS_ALERT_MAIL + "." + suffix;
        String keptPropertyName = DOMIBUS_ALERT_MAIL + "." + keptSuffix;
        String template = getTemplateChildInputName(DOMIBUS_ALERT_MAIL);
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setShowDomain(true);
        filter.setName(keptPropertyName);
        try {
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_ALERT_MAIL, suffix, Map.of(template, "deleted"), true);
            domainContextProvider.setCurrentDomain(keptDomain);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_ALERT_MAIL, keptSuffix, Map.of(template, "kept"), true);
            domainContextProvider.setCurrentDomain(defaultDomain);
            if (clusterCommand) {
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, propertyName));
            } else {
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, suffix, true);
            }
            assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
            assertDomainPropertyValuePersistedOnDisk(keptDomain, keptPropertyName, "kept");
            domainContextProvider.setCurrentDomain(keptDomain);
            Assertions.assertEquals(List.of(keptPropertyName), configurationPropertyResourceHelper.getAllProperties(filter).stream()
                            .map(property -> property.getMetadata().getName()).toList(),
                    "Delete must retain the independent longer key before any metadata lookup can recreate it");
            Assertions.assertEquals("kept", configurationPropertyResourceHelper.getProperty(keptPropertyName).getValue());
        } finally {
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, keptPropertyName));
                    propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, propertyName));
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_duplicateAliases_rejectedBeforeWriting() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String parent = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
        String suffix = "it-duplicate-alias";
        String propertyName = parent + "." + suffix;
        String template = getTemplateChildInputName(parent);
        Map<String, String> values = new LinkedHashMap<>();
        values.put(template, "5");
        values.put(parent + "." + template, "7");
        List<String> snapshot = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        try {
            Assertions.assertEquals(2, values.size());
            domibusPropertyChangeNotifier.addListener(rejectingListener);
            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(parent, suffix, values, true));
            LOG.info("Expected rejection of aliases resolving to the same child [{}]", propertyName, failure);
            assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            Assertions.assertTrue(failure.getMessage().contains("Duplicate"),
                    "Duplicate concrete names must be rejected by input validation before notifying listeners");
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.createChildProperties(parent, suffix, Map.of(template, "5"), true);
            Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
        } finally {
            removeTestPropertyListener(rejectingListener);
            try {
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, propertyName));
            } finally {
                restoreDomainPropertiesFile(defaultDomain, snapshot);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {DOMIBUS_ALERT_MAIL, DOMIBUS_PROPERTY_VAULT_PROPERTY})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createAndDeleteChildProperties_nonDomainScope_isolatedFromDomain(String parentPropertyName) {
        authWithSuper();
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-super-isolation";
        String propertyName = parentPropertyName + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(parentPropertyName);
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(propertyName);
        filter.setShowDomain(false);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    parentPropertyName, suffix, Map.of(templateChildInputName, "domain-value"), true);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty(),
                    "A domain-only child must not appear in the global/super property list");

            configurationPropertyResourceHelper.createChildProperties(
                    parentPropertyName, suffix, Map.of(templateChildInputName, "super-value"), false);
            List<DomibusProperty> superProperties = configurationPropertyResourceHelper.getAllProperties(filter);
            Assertions.assertEquals(1, superProperties.size());
            Assertions.assertEquals("super-value", superProperties.get(0).getValue());
            Assertions.assertEquals("domain-value", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "domain-value");

            configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, suffix, false);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertEquals("domain-value", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
        } finally {
            try {
                configurationPropertyResourceHelper.deleteChildProperties(parentPropertyName, suffix, false);
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void setProperty_explicitDomain_validatesExistenceOnTargetDomain(boolean existsOnTargetDomain) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-explicit-domain";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        Authentication callerAuthentication = SecurityContextHolder.getContext().getAuthentication();
        List<Domain> listenerDomains = new ArrayList<>();
        List<Authentication> listenerAuthentications = new ArrayList<>();
        DomibusPropertyChangeListener contextListener = new SinglePropertyListener(propertyName) {

            @Override
            public void propertyValueChanged(String domainCode, String changedPropertyName, String propertyValue) {
                listenerDomains.add(domainContextProvider.getCurrentDomainSafely());
                listenerAuthentications.add(SecurityContextHolder.getContext().getAuthentication());
            }
        };
        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                    Map.of(templateChildInputName, "5"), true);
            Domain callerDomain = existsOnTargetDomain ? RED_DOMAIN : defaultDomain;
            Domain targetDomain = existsOnTargetDomain ? defaultDomain : RED_DOMAIN;
            domainContextProvider.setCurrentDomain(callerDomain);
            domibusPropertyChangeNotifier.addListener(contextListener);

            if (existsOnTargetDomain) {
                Assertions.assertDoesNotThrow(() -> domibusPropertyProvider.setProperty(targetDomain, propertyName, "7", false));
            } else {
                DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                        () -> domibusPropertyProvider.setProperty(targetDomain, propertyName, "7", false));
                LOG.info("Expected rejection of Update for absent property [{}] on domain [{}]", propertyName, targetDomain, failure);
                Assertions.assertTrue(failure.getMessage().contains("does not exist"));
            }

            Assertions.assertEquals(callerDomain, domainContextProvider.getCurrentDomainSafely());
            Assertions.assertEquals(callerAuthentication, SecurityContextHolder.getContext().getAuthentication());
            Assertions.assertEquals(existsOnTargetDomain ? List.of(targetDomain) : List.of(), listenerDomains);
            Assertions.assertEquals(existsOnTargetDomain ? List.of(callerAuthentication) : List.of(), listenerAuthentications);
            String expectedDefaultValue = existsOnTargetDomain ? "7" : "5";
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, expectedDefaultValue);
            Assertions.assertEquals(expectedDefaultValue, domibusPropertyProvider.getProperty(defaultDomain, propertyName));
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
        } finally {
            removeTestPropertyListener(contextListener);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(
                            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true);
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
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
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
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
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_directLeafTemplateParents_arePersistedAndReadable() {
        authWithSuper();

        assertDirectLeafChildCreatedAndReadable(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, "it-created-mpc", "5", true, DomibusPropertyMetadata.Type.NUMERIC);
        assertDirectLeafChildCreatedAndReadable(DOMIBUS_PROPERTY_VAULT_PROPERTY, "it-created-vault-key", "managedValue", true, DomibusPropertyMetadata.Type.STRING);
        assertDirectLeafChildCreatedAndReadable(DOMIBUS_ALERT_MAIL, "it.created.mail.setting", "mailValue", true, DomibusPropertyMetadata.Type.STRING);
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void deleteChildProperties_directLeafTemplateParents_deleteOnlyRequestedSuffix() {
        authWithSuper();

        assertDirectLeafChildDeletedForParent(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, "it-deleted-mpc", "3", "it-kept-mpc", "7", true);
        assertDirectLeafChildDeletedForParent(DOMIBUS_PROPERTY_VAULT_PROPERTY, "it-deleted-vault-key", "deletedManagedValue", "it-kept-vault-key", "keptManagedValue", true);
        assertDirectLeafChildDeletedForParent(DOMIBUS_ALERT_MAIL, "it.deleted.mail.setting", "deletedMailValue", "it.kept.mail.setting", "keptMailValue", true);
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_securityProfile_materializesAllChildrenForCreatedSuffix() {
        String profileSuffix = "it-created-profile-materialized";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> childPropertyValues = new LinkedHashMap<>();
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.FALSE.toString());
        childPropertyValues.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    childPropertyValues,
                    true);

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
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_dispatcherPriority_materializesAllChildrenForCreatedRule() {
        String ruleName = "it-created-rule-materialized";
        String servicePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_SERVICE);
        String actionPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_ACTION);
        String valuePropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_VALUE);
        String concurrencyPropertyName = getDispatcherPriorityPropertyName(ruleName, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY);
        List<String> originalFileContent = readDefaultDomainPropertiesFileLines();

        Map<String, String> childPropertyValues = new LinkedHashMap<>();
        childPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_SERVICE, "service.created");
        childPropertyValues.put(DOMIBUS_DISPATCHER_PRIORITY_VALUE, "9");

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_DISPATCHER_PRIORITY,
                    ruleName,
                    childPropertyValues,
                    true);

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

    private void assertPropertyMissingOnDisk(String propertyName) {
        Properties properties = loadDefaultDomainPropertiesFromDisk();
        Assertions.assertNull(properties.getProperty(DEFAULT_DOMAIN_PREFIX + propertyName));
    }
}
