package eu.domibus.core.property.vault;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.property.AbstractPropertyResourceIT;
import eu.europa.ec.edelivery.vault.api.VaultApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;

public class ComposablePropertyVaultIT extends AbstractPropertyResourceIT {

    private static final String PROFILE_SUFFIX = "it-vault-profile";
    private static final String PROFILE_PREFIX = DOMIBUS_SECURITY_PROFILE + "." + PROFILE_SUFFIX + ".";
    private static final String SIGN_PASSWORD = PROFILE_PREFIX + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD;
    private static final String DECRYPT_PASSWORD = PROFILE_PREFIX + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD;
    private static final String ENABLED = PROFILE_PREFIX + DOMIBUS_SECURITY_PROFILE_ENABLED;

    @Autowired
    private DomibusVaultPropertyProvider vaultPropertyProvider;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private CacheManager cacheManager;

    private final Map<String, String> originalSettings = new LinkedHashMap<>();
    private final Map<Domain, List<String>> originalFiles = new LinkedHashMap<>();
    private Map<String, VaultApi> originalVaults;
    private Map<String, Boolean> originalInitializationStatus;
    private Domain defaultDomain;

    @BeforeEach
    void configureVaults() {
        defaultDomain = domainContextProvider.getCurrentDomainSafely();
        originalVaults = new LinkedHashMap<>(vaultPropertyProvider.instances);
        originalInitializationStatus = new LinkedHashMap<>(vaultPropertyProvider.initializationStatusMap);
        for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
            originalFiles.put(domain, readDomainPropertiesFileLines(domain));
            configureProperty(domain, DOMIBUS_PROPERTY_VAULT_IMPLEMENTATION, DomibusVaultMock.class.getName());
            configureProperty(domain, DOMIBUS_PROPERTY_VAULT_ACTIVE, "true");
            configureProperty(domain, DOMIBUS_PROPERTY_VAULT_INCLUDE_REGEX, ".*\\.it-vault-profile\\..*password");
            configureProperty(domain, DOMIBUS_PROPERTY_VAULT_EXCLUDE_REGEX, "");
            configureProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "false");
            vaultPropertyProvider.onDomainRemoved(domain);
            vaultPropertyProvider.getVaultProvider(domain);
        }
        clearPropertyCaches();
        domainContextProvider.setCurrentDomain(defaultDomain);
    }

    @AfterEach
    void restorePropertiesAndVaults() {
        try {
            for (Map.Entry<Domain, List<String>> entry : originalFiles.entrySet()) {
                domainContextProvider.setCurrentDomain(entry.getKey());
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, PROFILE_SUFFIX, true);
                restoreDomainPropertiesFile(entry.getKey(), entry.getValue());
                assertGroupAbsent();
            }
        } finally {
            originalSettings.forEach((key, value) -> {
                if (value == null) {
                    propertyChangeManager.removeValueInDomibusPropertySource(key);
                } else {
                    propertyChangeManager.setValueInDomibusPropertySource(key, value);
                }
            });
            vaultPropertyProvider.instances.clear();
            vaultPropertyProvider.instances.putAll(originalVaults);
            vaultPropertyProvider.initializationStatusMap.clear();
            vaultPropertyProvider.initializationStatusMap.putAll(originalInitializationStatus);
            clearPropertyCaches();
            domainContextProvider.setCurrentDomain(defaultDomain);
        }
    }

    @ParameterizedTest
    @CsvSource({"false,sign-secret", "false,''", "true,sign-secret"})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    void createChildProperties_vaultValuesRemainDiscoverableAndDomainIsolated(boolean fileBackedSibling, String signSecret) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD, signSecret);
        values.put(DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD, "decrypt-secret");
        if (fileBackedSibling) {
            values.put(DOMIBUS_SECURITY_PROFILE_ENABLED, "false");
        }

        assertGroupAbsent();
        assertDomainPropertyMissingOnDisk(defaultDomain, SIGN_PASSWORD);
        assertDomainPropertyMissingOnDisk(defaultDomain, DECRYPT_PASSWORD);
        assertDomainPropertyMissingOnDisk(defaultDomain, ENABLED);

        // With no file-backed sibling, Add used to store the secrets and then fail building its response.
        List<DomibusProperty> created = configurationPropertyResourceHelper.createChildProperties(
                DOMIBUS_SECURITY_PROFILE, PROFILE_SUFFIX, values, true);

        assertEquals(values.size(), created.size());
        assertGroupReadable(signSecret, "decrypt-secret");
        assertSecretStoredOnlyInVault(defaultDomain, SIGN_PASSWORD, signSecret);
        assertSecretStoredOnlyInVault(defaultDomain, DECRYPT_PASSWORD, "decrypt-secret");
        assertDomainPropertyValuePersistedOnDisk(defaultDomain, ENABLED, fileBackedSibling ? "false" : null);
        assertTrue(globalPropertyMetadataManager.hasKnownProperty(ENABLED));
        assertEquals(fileBackedSibling ? "false" : null, configurationPropertyResourceHelper.getProperty(ENABLED).getValue());
        assertThrows(DomibusPropertyException.class, () -> configurationPropertyResourceHelper.createChildProperties(
                DOMIBUS_SECURITY_PROFILE, PROFILE_SUFFIX, values, true));

        domainContextProvider.setCurrentDomain(RED_DOMAIN);
        assertGroupAbsent();
        assertDomainPropertyMissingOnDisk(RED_DOMAIN, SIGN_PASSWORD);
        configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, PROFILE_SUFFIX, Map.of(
                DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD, "red-sign-secret",
                DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD, "red-decrypt-secret"), true);
        assertGroupReadable("red-sign-secret", "red-decrypt-secret");
        assertSecretStoredOnlyInVault(RED_DOMAIN, SIGN_PASSWORD, "red-sign-secret");
        assertSecretStoredOnlyInVault(RED_DOMAIN, DECRYPT_PASSWORD, "red-decrypt-secret");

        domainContextProvider.setCurrentDomain(defaultDomain);
        configurationPropertyResourceHelper.setPropertyValue(SIGN_PASSWORD, true, "updated-sign-secret");
        assertGroupReadable("updated-sign-secret", "decrypt-secret");
        assertSecretStoredOnlyInVault(defaultDomain, SIGN_PASSWORD, "updated-sign-secret");
        configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, PROFILE_SUFFIX, true);
        assertGroupAbsent();
        assertDomainPropertyMissingOnDisk(defaultDomain, SIGN_PASSWORD);
        assertDomainPropertyMissingOnDisk(defaultDomain, DECRYPT_PASSWORD);

        domainContextProvider.setCurrentDomain(RED_DOMAIN);
        assertGroupReadable("red-sign-secret", "red-decrypt-secret");

        // Discard both in-memory overrides so the file, not a surviving updated-property source, supplies the keys.
        propertyChangeManager.removeValueInDomibusPropertySource(RED_DOMAIN.getCode() + "." + SIGN_PASSWORD);
        propertyChangeManager.removeValueInDomibusPropertySource(RED_DOMAIN.getCode() + "." + DECRYPT_PASSWORD);
        domibusPropertyProvider.removeProperties(RED_DOMAIN);
        domibusPropertyProvider.loadProperties(RED_DOMAIN);
        clearPropertyCaches();
        assertGroupReadable("red-sign-secret", "red-decrypt-secret");
    }

    private void assertGroupReadable(String signSecret, String decryptSecret) {
        assertTrue(globalPropertyMetadataManager.hasKnownProperty(SIGN_PASSWORD));
        assertTrue(globalPropertyMetadataManager.hasKnownProperty(DECRYPT_PASSWORD));
        assertTrue(domibusPropertyProvider.getNestedProperties(DOMIBUS_SECURITY_PROFILE)
                .contains(PROFILE_SUFFIX + "." + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD));
        assertEquals(signSecret, configurationPropertyResourceHelper.getPasswordProperty(SIGN_PASSWORD));
        assertEquals(decryptSecret, configurationPropertyResourceHelper.getPasswordProperty(DECRYPT_PASSWORD));
        assertEquals(DomibusPropertyResourceHelperImpl.PASSWORD_MASK, configurationPropertyResourceHelper.getProperty(SIGN_PASSWORD).getValue());
        List<String> listedNames = configurationPropertyResourceHelper.getAllProperties(profileFilter()).stream()
                .map(property -> property.getMetadata().getName()).toList();
        assertTrue(listedNames.containsAll(List.of(SIGN_PASSWORD, DECRYPT_PASSWORD, ENABLED)));
    }

    private void assertGroupAbsent() {
        assertFalse(globalPropertyMetadataManager.hasKnownProperty(SIGN_PASSWORD));
        assertFalse(globalPropertyMetadataManager.hasKnownProperty(DECRYPT_PASSWORD));
        assertTrue(domibusPropertyProvider.getNestedProperties(DOMIBUS_SECURITY_PROFILE).stream()
                .noneMatch(name -> name.startsWith(PROFILE_SUFFIX + ".")));
        assertTrue(configurationPropertyResourceHelper.getAllProperties(profileFilter()).isEmpty());
        DomibusPropertyException failure = assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.getProperty(SIGN_PASSWORD));
        assertEquals("Unknown property: " + SIGN_PASSWORD, failure.getMessage());
    }

    private void assertSecretStoredOnlyInVault(Domain domain, String propertyName, String secret) {
        String key = domain.getCode() + "." + propertyName;
        DomibusVaultMock vault = (DomibusVaultMock) vaultPropertyProvider.getVaultProvider(domain);
        assertEquals(secret, vault.getSecrets().get(key));
        assertEquals("", environment.getProperty(key));
        assertDomainPropertyValuePersistedOnDisk(domain, propertyName, "");
    }

    private DomibusPropertiesFilter profileFilter() {
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(PROFILE_PREFIX);
        filter.setShowDomain(true);
        return filter;
    }

    private void configureProperty(Domain domain, String propertyName, String value) {
        String key = domain.getCode() + "." + propertyName;
        originalSettings.put(key, environment.getProperty(key));
        propertyChangeManager.setValueInDomibusPropertySource(key, value);
    }

    private void clearPropertyCaches() {
        cacheManager.getCache(DomibusLocalCacheService.DOMIBUS_PROPERTY_CACHE).clear();
        cacheManager.getCache(DomibusLocalCacheService.DOMIBUS_VAULT_MANAGED_PROPERTIES).clear();
    }
}
