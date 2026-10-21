package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.cluster.CommandExecutorService;
import eu.domibus.api.cluster.CommandService;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.*;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import eu.domibus.core.property.PropertyAddCommandTask;
import eu.domibus.core.property.PropertyChangeCommandTask;
import eu.domibus.core.property.PropertyDeleteCommandTask;
import eu.domibus.core.property.encryption.PasswordEncryptionContextFactory;
import eu.domibus.core.util.DomibusEncryptionException;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpiException;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import jakarta.jms.Topic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Service
public class DomibusPropertyResourceHelperIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyResourceHelperIT.class);
    private static final String DEFAULT_DOMAIN_PREFIX = "default.";
    private static final String DEFAULT_DOMAIN_PROPERTIES_RESOURCE = "domains/default/default-domibus.properties";
    private static final Domain RED_DOMAIN = new Domain("red", "Red");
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

    @Autowired
    private PropertyAddCommandTask propertyAddCommandTask;

    @Autowired
    private PropertyChangeCommandTask propertyChangeCommandTask;

    @Autowired
    private PropertyDeleteCommandTask propertyDeleteCommandTask;

    @Autowired
    private DomibusPropertyChangeNotifier domibusPropertyChangeNotifier;

    @Autowired
    private CommandService commandService;

    @Autowired
    private CommandExecutorService commandExecutorService;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    private PasswordEncryptionContextFactory passwordEncryptionContextFactory;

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

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_encryptionFailure_cleansMetadataAndPreservesOtherDomain(boolean otherDomain, boolean decryptPassword) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-encryption-failure";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String passwordChild = decryptPassword ? DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD
                : DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD;
        String passwordProperty = prefix + "." + passwordChild;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(passwordChild, "it-password");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(prefix);
        filter.setShowDomain(true);
        try {
            if (otherDomain) {
                domainContextProvider.setCurrentDomain(RED_DOMAIN);
                configurationPropertyResourceHelper.createChildProperties(
                        DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
                domainContextProvider.setCurrentDomain(defaultDomain);
            }
            DomibusPropertyMetadata sharedMetadata = globalPropertyMetadataManager.getAllProperties().get(passwordProperty);
            propertyProviderDispatcher.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "true", false);
            propertyProviderDispatcher.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES, passwordProperty, false);
            String keyLocation = passwordEncryptionContextFactory.getPasswordEncryptionContext(defaultDomain).getEncryptedKeyLocation();
            Assertions.assertTrue(originalRepository.exists(keyLocation), "The existing encryption fixture must support the subsequent retry");
            Mockito.doReturn(false).when(repository).exists(keyLocation);
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);

            DomibusEncryptionException failure = Assertions.assertThrows(DomibusEncryptionException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true));
            LOG.info("Expected encryption failure for first child [{}], shared with another domain [{}]", passwordProperty, otherDomain, failure);
            Assertions.assertTrue(failure.getMessage().contains("Could not find encrypted key"));
            assertDomainPropertyMissingOnDisk(defaultDomain, passwordProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(passwordProperty));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            if (otherDomain) {
                Assertions.assertNotNull(sharedMetadata);
                Assertions.assertSame(sharedMetadata, globalPropertyMetadataManager.getAllProperties().get(passwordProperty),
                        "Failed Add must retain the shared child metadata used by red");
            } else {
                Assertions.assertTrue(globalPropertyMetadataManager.getAllProperties().keySet().stream()
                                .noneMatch(name -> name.equals(prefix) || name.startsWith(prefix + ".")),
                        "Failed encryption before the first write must remove all newly materialized child metadata");
            }
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, passwordProperty);
            if (otherDomain) {
                Assertions.assertFalse(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
                Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
                assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "false");
            } else {
                Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            }
            domainContextProvider.setCurrentDomain(defaultDomain);
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            Assertions.assertEquals("it-password", configurationPropertyResourceHelper.getPasswordProperty(passwordProperty));
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
                domainContextProvider.setCurrentDomain(defaultDomain);
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE));
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES));
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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
            propertyProviderDispatcher.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "true", true);
            propertyProviderDispatcher.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES,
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
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void propertyClusterCommandTasks_addChangeAndDeleteComposableChild_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "cluster-admin1";
        String profilePrefix = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix;
        String enabledPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> notifiedDeletedProperties = new ArrayList<>();

        Assertions.assertTrue(propertyAddCommandTask.canHandle(Command.DOMIBUS_PROPERTY_ADD));
        Assertions.assertTrue(propertyChangeCommandTask.canHandle(Command.DOMIBUS_PROPERTY_CHANGE));
        Assertions.assertTrue(propertyDeleteCommandTask.canHandle(Command.DOMIBUS_PROPERTY_DELETE));

        DomibusPropertyChangeListener testListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return propertyName != null && propertyName.startsWith(profilePrefix);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                if (propertyValue == null) {
                    notifiedDeletedProperties.add(propertyName);
                }
            }
        };
        domibusPropertyChangeNotifier.addListener(testListener);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(profilePrefix);
        filter.setShowDomain(true);

        try {
            propertyAddCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, enabledPropertyName,
                    CommandProperty.PROPERTY_VALUE, Boolean.TRUE.toString()));
            propertyAddCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, expressionPropertyName,
                    CommandProperty.PROPERTY_VALUE, "cluster-expr"));

            List<String> defaultListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNames.containsAll(List.of(
                    enabledPropertyName, orderPropertyName, expressionPropertyName)));
            Assertions.assertEquals("cluster-expr", configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());
            Assertions.assertNull(configurationPropertyResourceHelper.getProperty(orderPropertyName).getValue());

            propertyChangeCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, expressionPropertyName,
                    CommandProperty.PROPERTY_VALUE, "cluster-expr-updated"));
            Assertions.assertEquals("cluster-expr-updated", configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> domibusPropertyProvider.setProperty(RED_DOMAIN, enabledPropertyName, Boolean.FALSE.toString(), true));

            domainContextProvider.setCurrentDomain(defaultDomain);
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, enabledPropertyName));
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, expressionPropertyName));

            assertDomainPropertyMissingOnDisk(defaultDomain, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, expressionPropertyName);
            Assertions.assertNull(domibusPropertyProvider.getProperty(expressionPropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(expressionPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());

            notifiedDeletedProperties.clear();
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString(),
                            DOMIBUS_SECURITY_PROFILE_ORDER, "15"),
                    true);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);

            Assertions.assertEquals(2, notifiedDeletedProperties.size(),
                    () -> "Expected delete notifications only for the 2 populated properties, but got: " + notifiedDeletedProperties);
            Assertions.assertTrue(notifiedDeletedProperties.containsAll(List.of(enabledPropertyName, orderPropertyName)));
        } finally {
            removeTestPropertyListener(testListener);
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void propertyClusterCommandTasks_deleteDirectLeafWithDottedSuffix_preservesOtherProperties() {
        authWithSuper();
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String deletedSuffix = "it.deleted.mail.setting";
        String keptSuffix = "it.kept.mail.setting";
        String deletedPropertyName = DOMIBUS_ALERT_MAIL + "." + deletedSuffix;
        String keptPropertyName = DOMIBUS_ALERT_MAIL + "." + keptSuffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_ALERT_MAIL);
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> originalRedFileContent = readDomainPropertiesFileLines(RED_DOMAIN);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setShowDomain(true);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, deletedSuffix, Map.of(templateChildInputName, "default-deleted"), true);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, keptSuffix, Map.of(templateChildInputName, "default-kept"), true);
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, deletedSuffix, Map.of(templateChildInputName, "red-kept"), true);

            domainContextProvider.setCurrentDomain(defaultDomain);
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, deletedPropertyName));
            assertDomainPropertyMissingOnDisk(defaultDomain, deletedPropertyName);
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, keptPropertyName, "default-kept");
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, deletedPropertyName, "red-kept");

            filter.setName(keptPropertyName);
            Assertions.assertEquals(List.of(keptPropertyName),
                    configurationPropertyResourceHelper.getAllProperties(filter).stream()
                            .map(property -> property.getMetadata().getName()).toList(),
                    "Deleting a dotted leaf on a cluster node must preserve its sibling metadata");

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            filter.setName(deletedPropertyName);
            Assertions.assertEquals(List.of(deletedPropertyName),
                    configurationPropertyResourceHelper.getAllProperties(filter).stream()
                            .map(property -> property.getMetadata().getName()).toList(),
                    "Deleting on default must preserve metadata needed by red");
            Assertions.assertEquals("red-kept", configurationPropertyResourceHelper.getProperty(deletedPropertyName).getValue());
        } finally {
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            restoreDomainPropertiesFile(RED_DOMAIN, originalRedFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void propertyChange_inheritedValue_preservesAbsentDomainOverride(boolean deleting) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "MPC_NAME";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        String defaultValue = domibusPropertyProvider.getProperty(defaultDomain, propertyName);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        List<String> observedValues = new ArrayList<>();
        DomibusPropertyChangeListener observer = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String name) {
                return propertyName.equals(name);
            }

            @Override
            public void propertyValueChanged(String domainCode, String name, String value) {
                observedValues.add(value);
                Assertions.assertEquals(value, domibusPropertyProvider.getProperty(name));
            }
        };
        try {
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            Assertions.assertEquals("1", domibusPropertyProvider.getProperty(propertyName));
            domibusPropertyChangeNotifier.addListener(observer);
            domibusPropertyChangeNotifier.addListener(rejectingListener);
            if (deleting) {
                Assertions.assertDoesNotThrow(() -> configurationPropertyResourceHelper.deleteChildProperties(
                        DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true),
                        "A fallback value is not a domain override to delete or notify");
            } else {
                DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                        () -> configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "7"));
                LOG.info("Expected rejection of domain override for inherited property [{}]", propertyName, failure);
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            Assertions.assertEquals("1", domibusPropertyProvider.getProperty(propertyName));
            Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            Assertions.assertEquals(deleting ? List.of() : List.of("7", "1"), observedValues);
            Assertions.assertEquals(defaultValue, domibusPropertyProvider.getProperty(defaultDomain, propertyName));
        } finally {
            removeTestPropertyListener(observer);
            removeTestPropertyListener(rejectingListener);
            try {
                domainContextProvider.setCurrentDomain(RED_DOMAIN);
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, propertyName));
            } finally {
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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

    @ParameterizedTest
    @ValueSource(strings = {DOMIBUS_ALERT_MAIL, DOMIBUS_PROPERTY_VAULT_PROPERTY})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_failure_leavesNoPropertyAndAllowsRetry(boolean rejectBroadcast) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-mpc";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        IllegalStateException transportFailure = new IllegalStateException("IT broker rejected property addition");
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(propertyName);
        filter.setShowDomain(true);

        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            if (rejectBroadcast) {
                Mockito.doThrow(transportFailure).when(transport).sendMessageToTopic(
                        Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }
            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                            Map.of(templateChildInputName, "5"), true));
            LOG.info("Expected rejection while creating property [{}], broadcast failure [{}]", propertyName, rejectBroadcast, failure);
            if (rejectBroadcast) {
                Assertions.assertSame(transportFailure, ExceptionUtils.throwableOfType(failure, IllegalStateException.class));
            } else {
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());

            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                    Map.of(templateChildInputName, "5"), true);
            Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
        } finally {
            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {Command.DOMIBUS_PROPERTY_ADD, Command.DOMIBUS_PROPERTY_DELETE, Command.DOMIBUS_PROPERTY_CHANGE})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void propertyClusterCommand_listenerFailure_retainsCommandForRetry(String commandName) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-retry-mpc";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        String targetServer = "it-property-retry";
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean adding = Command.DOMIBUS_PROPERTY_ADD.equals(commandName);
        boolean deleting = Command.DOMIBUS_PROPERTY_DELETE.equals(commandName);

        try {
            if (!adding) {
                configurationPropertyResourceHelper.createChildProperties(
                        DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                        Map.of(templateChildInputName, "5"), true);
            }
            commandService.createClusterCommand(commandName, targetServer, Map.of(
                    CommandProperty.ORIGIN_SERVER, "it-remote-property-origin",
                    CommandProperty.PROPERTY_NAME, propertyName,
                    CommandProperty.PROPERTY_VALUE, "7"));
            List<Command> originalCommands = commandService.findCommandsByServerName(targetServer);
            Assertions.assertEquals(1, originalCommands.size());
            Long commandId = originalCommands.get(0).getEntityId();
            domibusPropertyChangeNotifier.addListener(rejectingListener);

            executeInTransaction(() -> commandExecutorService.executeCommands(targetServer));

            List<Command> pendingCommands = commandService.findCommandsByServerName(targetServer);
            Assertions.assertEquals(List.of(commandId), pendingCommands.stream().map(Command::getEntityId).toList(),
                    "A rejected cluster command must remain persisted for retry");
            if (!adding) {
                assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
                Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            } else {
                assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);

            removeTestPropertyListener(rejectingListener);
            executeInTransaction(() -> commandExecutorService.executeCommands(targetServer));
            Assertions.assertTrue(commandService.findCommandsByServerName(targetServer).isEmpty());
            if (deleting) {
                assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            } else {
                assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "7");
                Assertions.assertEquals("7", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
        } finally {
            removeTestPropertyListener(rejectingListener);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(
                        DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true);
                for (Command pendingCommand : commandService.findCommandsByServerName(targetServer)) {
                    executeInTransaction(() -> commandService.deleteCommand(pendingCommand.getEntityId()));
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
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
        DomibusPropertyChangeListener contextListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String changedPropertyName) {
                return propertyName.equals(changedPropertyName);
            }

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

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void childPropertyLifecycle_emitsDistinctClusterCommandsForTargetScope(String scope) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        Domain targetDomain = "red".equals(scope) ? RED_DOMAIN : defaultDomain;
        boolean domainScope = !"super".equals(scope);
        String suffix = "it-cluster-emission";
        String propertyName = DOMIBUS_ALERT_MAIL + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_ALERT_MAIL);
        String profileSuffix = "it-no-cluster-emission";
        List<String> targetSnapshot = readDomainPropertiesFileLines(targetDomain);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        authWithSuper();

        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            Mockito.clearInvocations(transport);
            domainContextProvider.setCurrentDomain(targetDomain);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, suffix, Map.of(templateChildInputName, "initial"), domainScope);
            if (domainScope) {
                domainContextProvider.setCurrentDomain(targetDomain.equals(defaultDomain) ? RED_DOMAIN : defaultDomain);
                domibusPropertyProvider.setProperty(targetDomain, propertyName, "updated", true);
                domainContextProvider.setCurrentDomain(targetDomain);
            } else {
                configurationPropertyResourceHelper.setPropertyValue(propertyName, false, "updated");
            }
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, suffix, domainScope);

            ArgumentCaptor<InternalJmsMessage> messages = ArgumentCaptor.forClass(InternalJmsMessage.class);
            Mockito.verify(transport, Mockito.times(3)).sendMessageToTopic(
                    messages.capture(), Mockito.any(Topic.class), Mockito.eq(true));
            List<InternalJmsMessage> emitted = messages.getAllValues();
            Assertions.assertEquals(List.of(Command.DOMIBUS_PROPERTY_ADD, Command.DOMIBUS_PROPERTY_CHANGE, Command.DOMIBUS_PROPERTY_DELETE),
                    emitted.stream().map(message -> message.getProperties().get(Command.COMMAND)).toList());
            for (InternalJmsMessage message : emitted) {
                Assertions.assertEquals(propertyName, message.getProperties().get(CommandProperty.PROPERTY_NAME));
                Assertions.assertEquals(domainScope ? targetDomain.getCode() : null, message.getProperties().get(MessageConstants.DOMAIN));
            }
            Assertions.assertEquals("initial", emitted.get(0).getProperties().get(CommandProperty.PROPERTY_VALUE));
            Assertions.assertEquals("updated", emitted.get(1).getProperties().get(CommandProperty.PROPERTY_VALUE));
            Assertions.assertFalse(emitted.get(2).getProperties().containsKey(CommandProperty.PROPERTY_VALUE));

            Mockito.clearInvocations(transport);
            domainTaskExecutor.submit(() -> {
                propertyAddCommandTask.execute(emitted.get(0).getProperties());
                Assertions.assertEquals("initial", domibusPropertyProvider.getProperty(propertyName));
                propertyChangeCommandTask.execute(emitted.get(1).getProperties());
                Assertions.assertEquals("updated", domibusPropertyProvider.getProperty(propertyName));
                propertyDeleteCommandTask.execute(emitted.get(2).getProperties());
                Assertions.assertNull(domibusPropertyProvider.getProperty(propertyName));
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            }, domainScope ? targetDomain : null);
            Mockito.verifyNoInteractions(transport);

            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, profileSuffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            Mockito.verifyNoInteractions(transport);
        } finally {
            try {
                domainContextProvider.setCurrentDomain(targetDomain);
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, suffix, domainScope);
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(targetDomain, targetSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void createChildProperties_failure_restoresWholeGroupAndAllowsRetry(boolean rejectPersistence) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-profile-group";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DOMIBUS_SECURITY_PROFILE_ENABLED, "true");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(orderProperty);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusConfigurationManagerSpiException persistenceFailure =
                new DomibusConfigurationManagerSpiException("IT repository rejected second group property");
        AtomicInteger writes = new AtomicInteger();
        List<String> observedEnabledValues = new ArrayList<>();
        DomibusPropertyChangeListener observingListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return enabledProperty.equals(propertyName);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                observedEnabledValues.add(domibusPropertyProvider.getProperty(propertyName));
            }
        };
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(prefix);
        filter.setShowDomain(true);

        try {
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            domainContextProvider.setCurrentDomain(defaultDomain);
            domibusPropertyChangeNotifier.addListener(observingListener);
            if (rejectPersistence) {
                Mockito.doAnswer(invocation -> {
                    DomibusResource resource = invocation.getArgument(0);
                    if (resource.getLocation().endsWith(DEFAULT_DOMAIN_PROPERTIES_RESOURCE) && writes.incrementAndGet() == 2) {
                        throw persistenceFailure;
                    }
                    return invocation.callRealMethod();
                }).when(repository).storeResource(Mockito.any(DomibusResource.class));
                ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }

            RuntimeException failure = Assertions.assertThrows(RuntimeException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true));
            LOG.info("Expected rejection of the second property in group [{}], persistence failure [{}]", prefix, rejectPersistence, failure);
            if (rejectPersistence) {
                Assertions.assertSame(persistenceFailure,
                        ExceptionUtils.throwableOfType(failure, DomibusConfigurationManagerSpiException.class));
            } else {
                Assertions.assertInstanceOf(DomibusPropertyException.class, failure);
                Assertions.assertEquals("IT listener rejected " + orderProperty, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(defaultDomain, enabledProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledProperty));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertEquals(rejectPersistence ? Collections.singletonList(null) : Arrays.asList("true", null), observedEnabledValues,
                    "A listener that observed the new group must be notified of its removal after rollback");

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "false");
            domainContextProvider.setCurrentDomain(defaultDomain);
            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            Assertions.assertEquals("true", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            removeTestPropertyListener(rejectingListener);
            removeTestPropertyListener(observingListener);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void deleteChildProperties_failure_restoresWholeGroupAndAllowsRetry(boolean rejectPersistence) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-delete-group";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DOMIBUS_SECURITY_PROFILE_ENABLED, "false");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusConfigurationManagerSpiException persistenceFailure =
                new DomibusConfigurationManagerSpiException("IT repository rejected second group deletion");
        AtomicInteger deletions = new AtomicInteger();
        AtomicInteger writes = new AtomicInteger();
        DomibusPropertyException listenerFailure = new DomibusPropertyException("IT listener rejected second group deletion");
        DomibusPropertyChangeListener rejectingListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return enabledProperty.equals(propertyName) || orderProperty.equals(propertyName);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                if (propertyValue == null && deletions.incrementAndGet() == 2) {
                    throw listenerFailure;
                }
            }
        };
        try {
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "true"), true);
            domainContextProvider.setCurrentDomain(defaultDomain);
            if (rejectPersistence) {
                Mockito.doAnswer(invocation -> {
                    DomibusResource resource = invocation.getArgument(0);
                    if (resource.getLocation().endsWith(DEFAULT_DOMAIN_PROPERTIES_RESOURCE) && writes.incrementAndGet() == 2) {
                        throw persistenceFailure;
                    }
                    return invocation.callRealMethod();
                }).when(repository).storeResource(Mockito.any(DomibusResource.class));
                ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }

            RuntimeException failure = Assertions.assertThrows(RuntimeException.class,
                    () -> configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true));
            LOG.info("Expected rejection of second deletion in group [{}], persistence failure [{}]", prefix, rejectPersistence, failure);
            if (rejectPersistence) {
                Assertions.assertSame(persistenceFailure,
                        ExceptionUtils.throwableOfType(failure, DomibusConfigurationManagerSpiException.class));
            } else {
                Assertions.assertSame(listenerFailure, failure);
            }
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, enabledProperty, "false");
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, orderProperty, "17");
            Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertEquals("true", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "true");
            domainContextProvider.setCurrentDomain(defaultDomain);

            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
            assertDomainPropertyMissingOnDisk(defaultDomain, enabledProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledProperty));
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            removeTestPropertyListener(rejectingListener);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void propertyChange_failure_restoresListenerState(boolean deleting, boolean rejectBroadcast) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String parent = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
        String suffix = "it-listener-rollback";
        String propertyName = parent + "." + suffix;
        List<String> snapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> observedValues = new ArrayList<>();
        DomibusPropertyChangeListener observer = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String name) {
                return propertyName.equals(name);
            }

            @Override
            public void propertyValueChanged(String domainCode, String name, String value) {
                observedValues.add(value);
                Assertions.assertEquals(value, domibusPropertyProvider.getProperty(name),
                        "Listeners must observe the restored provider state during rollback");
            }
        };
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        IllegalStateException transportFailure = new IllegalStateException("IT broker rejected property change");
        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            configurationPropertyResourceHelper.createChildProperties(
                    parent, suffix, Map.of(getTemplateChildInputName(parent), "5"), true);
            Mockito.clearInvocations(transport);
            domibusPropertyChangeNotifier.addListener(observer);
            if (rejectBroadcast) {
                Mockito.doThrow(transportFailure).when(transport).sendMessageToTopic(
                        Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }
            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class, () -> {
                if (deleting) {
                    configurationPropertyResourceHelper.deleteChildProperties(parent, suffix, true);
                } else {
                    configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "7");
                }
            });
            LOG.info("Expected property rejection: deleting [{}], broadcast failure [{}]", deleting, rejectBroadcast, failure);
            if (rejectBroadcast) {
                Assertions.assertSame(transportFailure, ExceptionUtils.throwableOfType(failure, IllegalStateException.class));
            } else {
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
            Assertions.assertEquals("5", domibusPropertyProvider.getProperty(propertyName));
            Assertions.assertEquals(Arrays.asList(deleting ? null : "7", "5"), observedValues,
                    "Listeners that applied a rejected change must receive the restored value");
            Mockito.verify(transport, Mockito.times(rejectBroadcast ? 1 : 0)).sendMessageToTopic(
                    Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
        } finally {
            removeTestPropertyListener(observer);
            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(parent, suffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(defaultDomain, snapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles={"AP_ADMIN"})
    public void setProperty_listenerFailure_restoresAbsentSibling() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-sibling";
        String enabledProperty = DOMIBUS_SECURITY_PROFILE + "." + suffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = DOMIBUS_SECURITY_PROFILE + "." + suffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(orderProperty);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            Assertions.assertNull(domibusPropertyProvider.getProperty(orderProperty));
            domibusPropertyChangeNotifier.addListener(rejectingListener);

            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(orderProperty, true, "17"));
            LOG.info("Expected rejection while setting previously unset sibling [{}]", orderProperty, failure);
            Assertions.assertEquals("IT listener rejected " + orderProperty, failure.getMessage());
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertNull(domibusPropertyProvider.getProperty(orderProperty));
            Assertions.assertEquals("false", domibusPropertyProvider.getProperty(enabledProperty));

            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.setPropertyValue(orderProperty, true, "17");
            Assertions.assertEquals("17", domibusPropertyProvider.getProperty(orderProperty));
        } finally {
            removeTestPropertyListener(rejectingListener);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    private DomibusPropertyChangeListener rejectingPropertyListener(String rejectedPropertyName) {
        return new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return rejectedPropertyName.equals(propertyName);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                throw new DomibusPropertyException("IT listener rejected " + propertyName);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private void removeTestPropertyListener(DomibusPropertyChangeListener listener) {
        List<DomibusPropertyChangeListener> listeners =
                (List<DomibusPropertyChangeListener>) ReflectionTestUtils.getField(domibusPropertyChangeNotifier, "allPropertyChangeListeners");
        Objects.requireNonNull(listeners).remove(listener);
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
            .filter(propertyMetadata -> propertyMetadata.getName().contains("["))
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

    private void assertDomainPropertyValuePersistedOnDisk(Domain domain, String propertyName, String expectedValue) {
        Properties properties = loadDomainPropertiesFromDisk(domain);
        String actualValue = properties.getProperty(domain.getCode() + "." + propertyName);
        Assertions.assertEquals(expectedValue, actualValue);
    }

    private void assertDomainPropertyMissingOnDisk(Domain domain, String propertyName) {
        Properties properties = loadDomainPropertiesFromDisk(domain);
        Assertions.assertNull(properties.getProperty(domain.getCode() + "." + propertyName));
    }

    private Properties loadDefaultDomainPropertiesFromDisk() {
        return loadDomainPropertiesFromDisk(domainContextProvider.getCurrentDomainSafely());
    }

    private Properties loadDomainPropertiesFromDisk(Domain domain) {
        Properties properties = new Properties();
        try (InputStream inputStream = Files.newInputStream(getDomainPropertiesFile(domain).toPath())) {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read domain properties from disk for domain " + domain, e);
        }
        return properties;
    }

    private List<String> readDefaultDomainPropertiesFileLines() {
        return readDomainPropertiesFileLines(domainContextProvider.getCurrentDomainSafely());
    }

    private List<String> readDomainPropertiesFileLines(Domain domain) {
        try {
            return Files.readAllLines(getDomainPropertiesFile(domain).toPath());
        } catch (IOException e) {
            throw new IllegalStateException("Could not snapshot domain properties from disk for domain " + domain, e);
        }
    }

    private void restoreDefaultDomainPropertiesFile(List<String> originalFileContent) {
        restoreDomainPropertiesFile(domainContextProvider.getCurrentDomainSafely(), originalFileContent);
    }

    private void restoreDomainPropertiesFile(Domain domain, List<String> originalFileContent) {
        try {
            Files.write(getDomainPropertiesFile(domain).toPath(), originalFileContent);
            domibusPropertyProvider.removeProperties(domain);
            domibusPropertyProvider.loadProperties(domain);
        } catch (IOException e) {
            throw new IllegalStateException("Could not restore domain properties on disk for domain " + domain, e);
        }
    }

    private File getDomainPropertiesFile(Domain domain) {
        String configurationFileName = domibusConfigurationService.getConfigurationFileName(domain);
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
