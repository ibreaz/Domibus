package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.*;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.api.util.DomibusIOUtil;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.cache.DomibusCacheKey;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.property.vault.DomibusVaultPropertyProvider;
import eu.domibus.core.property.vault.PropertyVaultHelper;
import eu.domibus.core.spring.DomibusResourceUtil;
import eu.domibus.core.util.backup.BackupService;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.europa.ec.edelivery.vault.api.VaultApi;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_BACKUP_HISTORY_MAX;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_BACKUP_PERIOD_MIN;
import static eu.domibus.api.property.Module.MSH;
import static eu.domibus.api.property.Module.UNKNOWN;

/**
 * Responsible for changing the values of domibus properties
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
public class PropertyChangeManager {

    public static final String LINE_COMMENT_PREFIX = "#";
    public static final String PROPERTY_VALUE_DELIMITER = "=";

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertyChangeManager.class);

    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;

    private final PropertyRetrieveManager propertyRetrieveManager;

    private final DomibusPropertyChangeNotifier propertyChangeNotifier;

    private final PasswordEncryptionService passwordEncryptionService;

    private final PropertyProviderHelper propertyProviderHelper;

    private final ConfigurableEnvironment environment;

    private final DomibusLocalCacheService domibusLocalCacheService;

    private final DomibusCacheService domibusCacheService;

    private final DomibusConfigurationService domibusConfigurationService;

    private final BackupService backupService;

    private final DomibusCoreMapper coreMapper;

    protected DomibusIOUtil domibusIoUtil;

    protected DomibusVaultPropertyProvider domibusVaultPropertyProvider;

    private final PropertyVaultHelper propertyVaultHelper;

    public PropertyChangeManager(GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                 PropertyRetrieveManager propertyRetrieveManager,
                                 PropertyProviderHelper propertyProviderHelper,
                                 ConfigurableEnvironment environment,
                                 // needs to be lazy because we do have a conceptual cyclic dependency:
                                 // BeanX->PropertyProvider->PropertyChangeManager->PropertyChangeNotifier->PropertyChangeListenerX->BeanX
                                 @Lazy DomibusPropertyChangeNotifier propertyChangeNotifier, DomibusLocalCacheService domibusLocalCacheService,
                                 DomibusConfigurationService domibusConfigurationService, BackupService backupService, DomibusCoreMapper coreMapper,
                                 DomibusIOUtil domibusIoUtil,
                                 PropertyVaultHelper propertyVaultHelper,
                                 DomibusVaultPropertyProvider domibusVaultPropertyProvider,
                                 PasswordEncryptionService passwordEncryptionService,
                                 DomibusCacheService domibusCacheService) {
        this.domibusCacheService = domibusCacheService;
        this.passwordEncryptionService = passwordEncryptionService;
        this.propertyRetrieveManager = propertyRetrieveManager;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.propertyProviderHelper = propertyProviderHelper;
        this.environment = environment;
        this.propertyChangeNotifier = propertyChangeNotifier;
        this.domibusLocalCacheService = domibusLocalCacheService;
        this.domibusConfigurationService = domibusConfigurationService;
        this.backupService = backupService;
        this.coreMapper = coreMapper;
        this.domibusIoUtil = domibusIoUtil;
        this.domibusVaultPropertyProvider = domibusVaultPropertyProvider;
        this.propertyVaultHelper = propertyVaultHelper;
    }

    public void setInternalOrExternalProperty(Domain domain, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        DomibusCacheKey.Property cacheKey = new DomibusCacheKey.Property(
                propertyProviderHelper.getCacheKeyValue(domain, propMeta));
        domibusCacheService.evictProperty(cacheKey);

        if (propMeta.isStoredGlobally()) {
            setPropertyValue(domain, propertyName, propertyValue, broadcast);
            return;
        }

        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
        if (manager == null) {
            throw new DomibusPropertyException("Could not find manager for not globally stored property " + propertyName);
        }

        setExternalPropertyValue(domain, propertyName, propertyValue, broadcast, manager);
    }

    protected void setExternalPropertyValue(Domain domain, String propertyName, String propertyValue, boolean broadcast, DomibusPropertyManagerExt manager) {
        if (domain == null) {
            LOG.debug("Setting property [{}] of manager [{}] without domain.", propertyName, manager);
            manager.setKnownPropertyValue(propertyName, propertyValue);
            return;
        }
        LOG.debug("Setting property [{}] of manager [{}] on domain [{}].", propertyName, manager, domain);
        manager.setKnownPropertyValue(domain.getCode(), propertyName, propertyValue, broadcast);
    }

    protected void setPropertyValue(Domain domain, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        // Snapshot the domain override, not its fallback, so rollback can restore absence.
        String oldValue = getStoredPropertyValue(domain, propertyName, propMeta);

        //try to set the new value
        doSetPropertyValue(domain, propMeta, propertyName, propertyValue);

        //let the custom property listeners do their job but on the unformatted value
        signalPropertyValueChanged(domain, propertyName, propertyValue, broadcast, propMeta, oldValue);
    }

    /**
     * Reads the stored override without inheriting a fallback value, so rollback can restore absence.
     */
    private String getStoredPropertyValue(Domain domain, String propertyName, DomibusPropertyMetadata metadata) {
        return propertyRetrieveManager.getPropertyValue(getPropertyKey(domain, propertyName), domain, metadata);
    }

    private String getDomainCode(Domain domain) {
        return domain == null ? null : domain.getCode();
    }

    protected void createPropertyValue(Domain domain, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException {
        createPropertyValues(domain, Collections.singletonMap(propertyName, propertyValue), broadcast);
    }

    /**
     * Persists the supplied children before notifying listeners, which may reload the whole group.
     * On failure, attempts to restore every attempted write, including absence for new children.
     * This local restoration does not undo cluster commands that have already been sent.
     */
    protected void createPropertyValues(Domain domain, Map<String, String> properties, boolean broadcast) {
        Map<String, String> previousValues = new LinkedHashMap<>();
        Map<String, String> storedValues = new LinkedHashMap<>();
        Set<String> propertiesToBroadcast = new LinkedHashSet<>();
        try {
            for (Map.Entry<String, String> property : properties.entrySet()) {
                String propertyName = property.getKey();
                DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
                // Child metadata already exists, so even encryption failure needs the same rollback cleanup.
                previousValues.put(propertyName, getStoredPropertyValue(domain, propertyName, metadata));
                String storedValue = passwordEncryptionService.encryptPropertyIfApplicable(domain, propertyName, property.getValue());
                doSetPropertyValue(domain, metadata, propertyName, storedValue);
                storedValues.put(propertyName, storedValue);
                if (broadcast && metadata.isClusterAware()) {
                    propertiesToBroadcast.add(propertyName);
                }
            }
            propertyChangeNotifier.signalPropertiesAdded(getDomainCode(domain), storedValues, propertiesToBroadcast);
        } catch (RuntimeException failure) {
            restorePropertyValues(domain, previousValues, failure);
            throw failure;
        }
    }

    /**
     * Attempts to restore all affected properties before notifying Domibus property change listeners.
     * Only successfully restored properties are notified, without broadcasting cluster commands.
     * If a restoration fails, listeners may still observe a partially restored group; the restoration
     * failure is retained as a suppressed exception on the original failure.
     */
    private void restorePropertyValues(Domain domain, Map<String, String> previousValues, RuntimeException failure) {
        Set<String> restoredProperties = new LinkedHashSet<>();
        for (Map.Entry<String, String> property : previousValues.entrySet()) {
            String propertyName = property.getKey();
            if (restorePropertyValue(domain, propertyName, property.getValue(), failure)) {
                restoredProperties.add(propertyName);
            }
        }
        for (String propertyName : restoredProperties) {
            notifyRestoredProperty(domain, propertyName, previousValues.get(propertyName), failure);
        }
    }

    private void notifyRestoredProperty(Domain domain, String propertyName, String previousValue, RuntimeException failure) {
        try {
            if (previousValue == null) {
                globalPropertyMetadataManager.removeComposableChildrenForProperty(propertyName);
                propertyChangeNotifier.signalPropertyDeleted(getDomainCode(domain),
                        propertyName, getInternalPropertyValue(domain, propertyName), false);
            } else {
                propertyChangeNotifier.signalPropertyValueChanged(getDomainCode(domain), propertyName, previousValue, false);
            }
        } catch (RuntimeException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    protected void deletePropertyValue(Domain domain, String propertyName, boolean broadcast) throws DomibusPropertyException {
        deletePropertyValues(domain, List.of(propertyName), broadcast);
    }

    /**
     * Removes child property values stored for the target domain before notifying Domibus property
     * change listeners, retaining their previous values for rollback of the group. Inherited fallback
     * values are not domain overrides to delete. A null domain targets global or super properties.
     */
    protected void deletePropertyValues(Domain domain, List<String> propertyNames, boolean broadcast) {
        Map<String, String> previousValues = new LinkedHashMap<>();
        try {
            for (String propertyName : propertyNames) {
                DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
                String oldValue = getStoredPropertyValue(domain, propertyName, metadata);
                if (oldValue == null) {
                    LOG.debug("Skipping deletion of property [{}] on domain [{}] because it has no value.", propertyName, domain);
                    continue;
                }
                previousValues.put(propertyName, oldValue);
                removePersistedPropertyValue(domain, propertyName, metadata);
            }
            for (String propertyName : previousValues.keySet()) {
                DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
                propertyChangeNotifier.signalPropertyDeleted(getDomainCode(domain),
                        propertyName, getInternalPropertyValue(domain, propertyName), broadcast && metadata.isClusterAware());
            }
        } catch (RuntimeException failure) {
            restorePropertyValues(domain, previousValues, failure);
            throw failure;
        }
    }

    private void removePersistedPropertyValue(Domain domain, String propertyName, DomibusPropertyMetadata propMeta) {
        String propertyKey = getPropertyKey(domain, propertyName);
        removeFromFileOrExternalRepository(domain, propertyName, propertyKey);
        removeValueInDomibusPropertySource(propertyKey);
        domibusLocalCacheService.evict(DomibusLocalCacheService.DOMIBUS_PROPERTY_CACHE, propertyProviderHelper.getCacheKeyValue(domain, propMeta));
    }

    private String prepareValueForSaving(String propertyValue, DomibusPropertyMetadata propMeta) {
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.REGEXP) {
            String serializableValue = propertyValue.replace("\\", "\\\\");
            LOG.debug("Property [{}] is of type REGEXP; escaping the value [{}] to [{}].", propMeta.getName(), propertyValue, serializableValue);
            return serializableValue;
        }

        return propertyValue;
    }

    /**
     * Reads the effective internal property value without the property cache, including the
     * configured fallback. Rollback snapshots must instead read the target property key directly.
     *
     * @param domain       the target domain, or {@code null} to use the current domain context;
     *                     a null current context selects global or super properties
     * @param propertyName the concrete property name
     * @return the effective internal value, or {@code null} when no value is available
     */
    protected String getInternalPropertyValue(Domain domain, String propertyName) {
        if (domain == null) {
            return propertyRetrieveManager.getInternalProperty(propertyName);
        }
        return propertyRetrieveManager.getInternalProperty(domain, propertyName);
    }

    protected void doSetPropertyValue(Domain domain, DomibusPropertyMetadata propMeta, String propertyName, String propertyValue) {
        String propertyKey = getPropertyKey(domain, propertyName);

        boolean isVaultActive = BooleanUtils.toBoolean(getInternalPropertyValue(domain, DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_ACTIVE));
        if (isVaultActive) {
            LOG.info("Vault is active; checking if we need to set the property [{}] in the vault.", propertyName);
            //vault is active
            final VaultApi vaultApi = domibusVaultPropertyProvider.getVaultProvider(domain);
            if (vaultApi == null) {
                throw new DomibusPropertyException("Vault is active, but the vault provider for domain [" + domain + "] is not found.");
            }

            final boolean shouldPropertyBeHandledInVault = propertyVaultHelper.isPropertyManagedInVault(
                    propertyName,
                    propMeta,
                    vaultPropertyName -> getInternalPropertyValue(domain, vaultPropertyName));
            if (shouldPropertyBeHandledInVault) {
                LOG.info("Property [{}] is a secret and will be stored in the Vault.", propertyName);

                vaultApi.storeSecret(propertyKey, propertyValue);
                if (propMeta.isDynamicChild()) {
                    // Nested-property discovery needs a domain-scoped key, also after reloading the configuration.
                    // Persist only an empty declaration; the child property's value remains in the Vault.
                    persistValueInDomibusEnvironmentAndInFileOrExternalRepository(domain, propertyName, "", propertyKey);
                }
            } else {
                LOG.info("Property [{}] will be stored as non-secret.", propertyName);
                persistValueInDomibusEnvironmentAndInFileOrExternalRepository(domain, propertyName, propertyValue, propertyKey);
            }
        } else {
            persistValueInDomibusEnvironmentAndInFileOrExternalRepository(domain, propertyName, propertyValue, propertyKey);
        }
        domibusLocalCacheService.evict(DomibusLocalCacheService.DOMIBUS_PROPERTY_CACHE,
                propertyProviderHelper.getCacheKeyValue(domain, propMeta));
    }

    private void persistValueInDomibusEnvironmentAndInFileOrExternalRepository(Domain domain, String propertyName, String propertyValue, String propertyKey) {
        LOG.info("Setting property [{}] in the environment and in the property repository.", propertyName);

        // A rejected repository write must not publish a value that only exists in memory.
        saveInFileOrExternalRepository(domain, propertyName, propertyValue, propertyKey);
        setValueInDomibusPropertySource(propertyKey, propertyValue);
    }

    private String getPropertyKey(Domain domain, String propertyName) {
        String propertyKey;
        //calculate property key
        if (propertyProviderHelper.isMultiTenantAware()) {
            // in multi-tenancy mode - some properties will be prefixed (depends on usage)
            propertyKey = computePropertyKeyInMultiTenancy(domain, propertyName);
        } else {
            // in single-tenancy mode - the property key is always the property name
            propertyKey = propertyName;
        }
        return propertyKey;
    }

    protected void signalPropertyValueChanged(Domain domain, String propertyName, String propertyValue,
                                              boolean broadcast, DomibusPropertyMetadata propMeta, String oldValue) {
        String domainCode = getDomainCode(domain);
        boolean shouldBroadcast = broadcast && propMeta.isClusterAware();
        LOG.debug("Property [{}] changed its value on domain [{}], broadcasting is [{}]", propMeta, domainCode, shouldBroadcast);

        try {
            propertyChangeNotifier.signalPropertyValueChanged(domainCode, propertyName, propertyValue, shouldBroadcast);
        } catch (DomibusPropertyException ex) {
            restorePropertyValues(domain, Collections.singletonMap(propertyName, oldValue), ex);
            throw ex;
        }
    }

    private boolean restorePropertyValue(Domain domain, String propertyName, String oldValue, RuntimeException failure) {
        try {
            DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
            if (oldValue == null) {
                // An empty value would keep the dynamic child present and could block a subsequent Add.
                removePersistedPropertyValue(domain, propertyName, metadata);
            } else {
                doSetPropertyValue(domain, metadata, propertyName, oldValue);
            }
            return true;
        } catch (RuntimeException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
            return false;
        }
    }

    protected String computePropertyKeyInMultiTenancy(Domain domain, String propertyName) {
        String propertyKey = null;
        DomibusPropertyMetadata prop = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (domain != null && prop.isDomain()) {
            propertyKey = computePropertyKeyForDomain(domain, propertyName, prop);
        } else {
            propertyKey = computePropertyKeyWithoutDomain(propertyName, prop);
        }
        return propertyKey;
    }

    private String computePropertyKeyWithoutDomain(String propertyName, DomibusPropertyMetadata prop) {
        String propertyKey = propertyName;
        if (prop.isSuper()) {
            propertyKey = propertyProviderHelper.getPropertyKeyForSuper(propertyName);
        } else {
            if (!prop.isGlobal()) {
                String error = String.format("Property [%s] is not applicable for global usage so it cannot be set.", propertyName);
                throw new DomibusPropertyException(error);
            }
        }
        return propertyKey;
    }

    private String computePropertyKeyForDomain(Domain domain, String propertyName, DomibusPropertyMetadata prop) {
        String propertyKey;
        if (prop.isDomain()) {
            propertyKey = propertyProviderHelper.getPropertyKeyForDomain(domain, propertyName);
        } else {
            String error = String.format("Property [%s] is not applicable for a specific domain so it cannot be set.", propertyName);
            throw new DomibusPropertyException(error);
        }
        return propertyKey;
    }

    public void setValueInDomibusPropertySource(String propertyKey, String propertyValue) {
        MutablePropertySources propertySources = environment.getPropertySources();
        DomibusPropertiesPropertySource domibusPropertiesPropertySource = (DomibusPropertiesPropertySource) propertySources.get(DomibusPropertiesPropertySource.NAME);
        domibusPropertiesPropertySource.setProperty(propertyKey, propertyValue);

        DomibusPropertiesPropertySource updatedDomibusPropertiesSource = (DomibusPropertiesPropertySource) propertySources.get(DomibusPropertiesPropertySource.UPDATED_PROPERTIES_NAME);
        updatedDomibusPropertiesSource.setProperty(propertyKey, propertyValue);
    }

    public void removeValueInDomibusPropertySource(String propertyKey) {
        MutablePropertySources propertySources = environment.getPropertySources();
        DomibusPropertiesPropertySource domibusPropertiesPropertySource = (DomibusPropertiesPropertySource) propertySources.get(DomibusPropertiesPropertySource.NAME);
        domibusPropertiesPropertySource.removeProperty(propertyKey);

        DomibusPropertiesPropertySource updatedDomibusPropertiesSource = (DomibusPropertiesPropertySource) propertySources.get(DomibusPropertiesPropertySource.UPDATED_PROPERTIES_NAME);
        updatedDomibusPropertiesSource.removeProperty(propertyKey);
    }

    protected void saveInFileOrExternalRepository(Domain domain, String propertyName, String propertyValue, String propertyKey) {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        String formattedPropertyValue = prepareValueForSaving(propertyValue, propMeta);

        DomibusResource propertyFile = getConfigurationFile(domain, propertyName);
        replacePropertyInFileOrExternalRepository(propertyFile, propertyKey, formattedPropertyValue, domain);
    }

    protected void removeFromFileOrExternalRepository(Domain domain, String propertyName, String propertyKey) {
        DomibusResource propertyFile = getConfigurationFile(domain, propertyName);
        removePropertyInFileOrExternalRepository(propertyFile, propertyKey, domain);
    }

    private DomibusResource getConfigurationFile(Domain domain, String propertyName) {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (StringUtils.equalsAny(propMeta.getModule(), MSH, UNKNOWN)) {
            LOG.debug("Getting property file for MSH property [{}] on domain [{}].", propertyName, domain);
            String domibusPropertyFileName = getDomibusPropertyFileName(domain, propMeta);
            return getResource(domibusPropertyFileName);
        } else {
            DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
            LOG.debug("Getting property file of external module [{}] property [{}] on domain [{}].", manager.getClass(), propertyName, domain);
            return getExternalModulePropertyFile(domain, manager, propMeta);
        }
    }

    private String getDomibusPropertyFileName(Domain domain, DomibusPropertyMetadata propMeta) {
        if (!propertyProviderHelper.isMultiTenantAware()) {
            String configurationFileName = domibusConfigurationService.getConfigurationFileName();
            LOG.debug("Properties file name in single-tenancy mode for property [{}] is [{}].", propMeta.getName(), configurationFileName);
            return configurationFileName;
        }
        if (domain != null && propMeta.isDomain()) {
            return getDomainDomibusPropertyFile(domain, propMeta);
        }
        return getGlobalOrSuperDomibusPropertyFileName(propMeta);
    }

    private String getGlobalOrSuperDomibusPropertyFileName(DomibusPropertyMetadata propMeta) {
        if (propMeta.isSuper()) {
            String configurationFileNameForSuper = domibusConfigurationService.getSuperConfigurationFileName();
            LOG.debug("Properties file name in multi-tenancy mode for super property [{}] is [{}].", propMeta.getName(), configurationFileNameForSuper);
            return configurationFileNameForSuper;
        }
        if (propMeta.isGlobal()) {
            String configurationFileName = domibusConfigurationService.getConfigurationFileName();
            LOG.debug("Properties file name in multi-tenancy mode for global property [{}] is [{}].", propMeta.getName(), configurationFileName);
            return configurationFileName;
        }
        throw new DomibusPropertyException(String.format("Property [%s] is not applicable for global or super usage so it cannot be set.", propMeta.getName()));
    }

    private String getDomainDomibusPropertyFile(Domain domain, DomibusPropertyMetadata propMeta) {
        if (propMeta.isDomain()) {
            String configurationFileName = domibusConfigurationService.getConfigurationFileName(domain);
            LOG.debug("Properties file name in multi-tenancy mode for property [{}] on domain [{}] is [{}].", propMeta.getName(), domain, configurationFileName);
            return configurationFileName;
        }
        throw new DomibusPropertyException(String.format("Property [%s] is not applicable for domain usage so it cannot be set.", propMeta.getName()));
    }

    private DomibusResource getExternalModulePropertyFile(Domain domain, DomibusPropertyManagerExt manager, DomibusPropertyMetadata propMeta) {
        if (!propertyProviderHelper.isMultiTenantAware()) {
            String configurationFileName = manager.getConfigurationFileName();
            LOG.debug("Properties file name in single-tenancy mode for property [{}] is [{}].", propMeta.getName(), configurationFileName);
            return getOrCreateDomibusResource(domain, propMeta, configurationFileName);
        }

        if (domain != null && propMeta.isDomain()) {
            return getDomainExternalModulePropertyFile(domain, manager, propMeta);
        }
        return getGlobalExternalModulePropertyFile(manager, propMeta);
    }

    private DomibusResource getOrCreateDomibusResource(Domain domain, DomibusPropertyMetadata propMeta, String configurationFileName) {
        DomibusResource resource = null;
        try {
            resource = getResource(configurationFileName);
        } catch (DomibusCoreException e) {
            LOG.info("Domain properties file for module [{}] and domain [{}] could not be found at the location [{}]", propMeta.getName(), domain, configurationFileName);
            //we write the stacktrace in debug
            LOG.debug("Domain properties file for module [{}] and domain [{}] could not be found at the location [{}]", propMeta.getName(), domain, configurationFileName, e);
        }

        if (resource == null) {
            //we create an empty resource so that the property will be written into later on
            resource = new DomibusResource(configurationFileName, configurationFileName, configurationFileName, null, null, null);
        }
        return resource;
    }

    private DomibusResource getGlobalExternalModulePropertyFile(DomibusPropertyManagerExt manager, DomibusPropertyMetadata propMeta) {
        if (propMeta.isGlobal()) {
            String configurationFileName = manager.getConfigurationFileName();
            LOG.debug("Properties file name in multi-tenancy mode for global property [{}] is [{}].", propMeta.getName(), configurationFileName);

            try {
                return getResource(configurationFileName);
            } catch (DomibusCoreException e) {
                throw new DomibusPropertyException(String.format("Global properties file for module [%s] could not be found at the location [%s]",
                        propMeta.getName(), configurationFileName));
            }
        }
        throw new DomibusPropertyException(String.format("Property [%s] is not applicable for global usage so it cannot be set.", propMeta.getName()));
    }

    private DomibusResource getDomainExternalModulePropertyFile(Domain domain, DomibusPropertyManagerExt manager, DomibusPropertyMetadata propMeta) {
        if (propMeta.isDomain()) {
            DomainDTO extDomain = coreMapper.domainToDomainDTO(domain);
            String configurationFileName = manager.getConfigurationFileName(extDomain)
                    .orElseThrow(() -> new DomibusPropertyException(String.format("Could not find properties file name for external module [%s] on domain [%s].",
                            manager.getClass(), domain)));
            LOG.debug("Properties file name in multi-tenancy mode for property [{}] on domain [{}] is [{}].", propMeta.getName(), domain, configurationFileName);
            return getOrCreateDomibusResource(domain, propMeta, configurationFileName);
        }
        throw new DomibusPropertyException(String.format("Property [%s] is not applicable for domain usage so it cannot be set.", propMeta.getName()));
    }

    private DomibusResource getResource(String domibusPropertyFileName) {
        final DomibusConfigurationManagerSpi domibusConfigurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();

        try {
            return domibusConfigurationProvider.getResource(domibusPropertyFileName, domibusPropertyFileName);
        } catch (DomibusCoreException e) {
            throw new DomibusPropertyException(String.format("Could not get content for file [%s]", domibusPropertyFileName), e);
        }
    }

    /**
     * Will close configurationFile.
     */
    protected void replacePropertyInFileOrExternalRepository(DomibusResource configurationFile, String propertyName, String newPropertyValue, Domain domain) {
        final List<String> lines = replaceOrAddProperty(configurationFile, propertyName, newPropertyValue);

        manageBackups(configurationFile, domain);

        try (ByteArrayInputStream byteArrayInputStream = domibusIoUtil.linesToInputStream(lines)) {
            //we set the new content on the resource
            configurationFile.setInputStream(byteArrayInputStream);
            final DomibusConfigurationManagerSpi domibusConfigurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
            domibusConfigurationProvider.storeResource(configurationFile);
        } catch (DomibusCoreException | IOException e) {
            throw new DomibusPropertyException(String.format("Could not write property [%s] to file [%s] ", propertyName, configurationFile), e);
        }
    }

    protected void removePropertyInFileOrExternalRepository(DomibusResource configurationFile, String propertyName, Domain domain) {
        final List<String> lines = removeProperty(configurationFile, propertyName);

        manageBackups(configurationFile, domain);

        try (ByteArrayInputStream byteArrayInputStream = domibusIoUtil.linesToInputStream(lines)) {
            configurationFile.setInputStream(byteArrayInputStream);
            final DomibusConfigurationManagerSpi domibusConfigurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
            domibusConfigurationProvider.storeResource(configurationFile);
        } catch (DomibusCoreException | IOException e) {
            throw new DomibusPropertyException(String.format("Could not delete property [%s] from file [%s] ", propertyName, configurationFile), e);
        }
    }

    /**
     * Will close configurationFileResource.
     */
    protected List<String> replaceOrAddProperty(DomibusResource configurationFileResource, String
            propertyName, String newPropertyValue) {
        String propertyNameValueLine = propertyName + PROPERTY_VALUE_DELIMITER + newPropertyValue;
        try {
            List<String> lines = getDomibusResourceLines(configurationFileResource);
            // to make sure we do not replace a property that lists other props (like encryption.property)
            int i = findLineWithProperty(propertyName, lines);
            if (i >= 0) {
                LOG.debug("Replacing property [{}] with value [{}].", propertyName, newPropertyValue);
                lines.set(i, propertyNameValueLine);
            } else {
                // could not find, so just add at the end
                LOG.debug("Could not find property [{}] (probably it had a fall-back value set in the global file); adding value [{}] at the end of the file.",
                        propertyName, newPropertyValue);
                lines.add(propertyNameValueLine);
            }
            return lines;
        } catch (DomibusCoreException e) {
            throw new DomibusPropertyException(String.format("Could not replace property [%s] with value [%s]", propertyName, newPropertyValue), e);
        }
    }

    protected List<String> removeProperty(DomibusResource configurationFileResource, String propertyName) {
        try {
            List<String> lines = getDomibusResourceLines(configurationFileResource);
            for (int index = lines.size() - 1; index >= 0; index--) {
                if (isPropertyLine(lines.get(index), propertyName)) {
                    LOG.debug("Removing the line [{}] of property [{}].", index + 1, propertyName);
                    lines.remove(index);
                }
            }
            return lines;
        } catch (DomibusCoreException e) {
            throw new DomibusPropertyException(String.format("Could not delete property [%s]", propertyName), e);
        }
    }

    /**
     * Will close configurationFileResource.
     */
    protected List<String> getDomibusResourceLines(DomibusResource configurationFileResource) {
        try (final InputStream inputStream = configurationFileResource.getInputStream()) {
            if (inputStream == null) {
                return new ArrayList<>();
            }
            return domibusIoUtil.readLines(inputStream, DomibusResourceUtil.locationOf(configurationFileResource));
        } catch (IOException e) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Could not read lines from resource [" + configurationFileResource + "]", e);
        }
    }

    public int findLineWithProperty(String propertyName, List<String> lines) {
        // go backwards so that, in case there are more than one line with the same property, replace the last one because it has precedence
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (isPropertyLine(lines.get(i), propertyName)) {
                // found it, exit
                LOG.debug("Found property [{}] in file.", propertyName);
                return i;
            }
        }
        return -1;
    }

    /**
     * Whether the line sets the property, commented out or not ("#name=value" or "name = value").
     * Only the key is matched: the value may contain any character, like U+0085 or U+2028, which the "." of a regular
     * expression does not match, and the dots of the property name are not wildcards.
     */
    protected boolean isPropertyLine(String line, String propertyName) {
        String text = StringUtils.removeStart(StringUtils.trim(line), LINE_COMMENT_PREFIX);
        return StringUtils.startsWith(text, propertyName)
                && StringUtils.stripStart(text.substring(propertyName.length()), null).startsWith(PROPERTY_VALUE_DELIMITER);
    }

    /**
     * Does not close configurationResource.
     */
    private void manageBackups(DomibusResource configurationResource, Domain domain) {
        Integer period = getPropertyValueAsInteger(domain, DOMIBUS_PROPERTY_BACKUP_PERIOD_MIN, 24);
        try {
            backupService.backupFileIfOlderThan(configurationResource, "backups", period);
        } catch (DomibusCoreException e) {
            throw new DomibusPropertyException(String.format("Could not back up [%s]", configurationResource), e);
        }

        Integer maxFiles = getPropertyValueAsInteger(domain, DOMIBUS_PROPERTY_BACKUP_HISTORY_MAX, 10);
        try {
            backupService.deleteBackupsIfMoreThan(configurationResource, maxFiles);
        } catch (DomibusCoreException e) {
            LOG.info("Could not delete back up history for [{}]", configurationResource, e);
        }
    }

    protected Integer getPropertyValueAsInteger(Domain domain, String propertyName, int defaultValue) {
        Integer timeout;
        String propVal = null;
        try {
            propVal = getInternalPropertyValue(domain, propertyName);
            timeout = Integer.valueOf(propVal);
        } catch (final NumberFormatException e) {
            LOG.warn("Could not parse the property [{}] value [{}] to an integer; returning [{}].", propertyName, propVal, defaultValue, e);
            timeout = defaultValue;
        }
        return timeout;
    }

}
