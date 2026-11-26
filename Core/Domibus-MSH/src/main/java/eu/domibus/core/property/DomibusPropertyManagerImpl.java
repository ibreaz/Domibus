package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyManager;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpiException;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.spring.DomibusResourceUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMAIN_TITLE;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;

/**
 * Inherits property reads and adds write orchestration and configuration reloads.
 * The separate primary {@link DomibusPropertyProviderImpl} bean supplies configuration to
 * task execution and password encryption without depending on this manager, breaking the
 * dependency cycles without lazy injection.
 */
@Service
public class DomibusPropertyManagerImpl extends DomibusPropertyProviderImpl implements DomibusPropertyManager {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyManagerImpl.class);

    private final PasswordEncryptionService passwordEncryptionService;

    private final DomibusPropertyWriteValidator domibusPropertyWriteValidator;

    private final DomibusConfigurationService domibusConfigurationService;

    private final DomibusLocalCacheService domibusLocalCacheService;

    private final PropertyChangeManager propertyChangeManager;

    private final PropertyOperationExecutor propertyOperationExecutor;

    public DomibusPropertyManagerImpl(GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                      PropertyProviderDispatcher propertyProviderDispatcher,
                                      PrimitivePropertyTypesManager primitivePropertyTypesManager,
                                      NestedPropertiesManager nestedPropertiesManager,
                                      ConfigurableEnvironment environment,
                                      PropertyProviderHelper propertyProviderHelper,
                                      PasswordDecryptionService passwordDecryptionService,
                                      PasswordEncryptionService passwordEncryptionService,
                                      DomibusPropertyWriteValidator domibusPropertyWriteValidator,
                                      DomibusConfigurationService domibusConfigurationService,
                                      DomibusLocalCacheService domibusLocalCacheService,
                                      PropertyChangeManager propertyChangeManager,
                                      PropertyOperationExecutor propertyOperationExecutor) {
        super(globalPropertyMetadataManager, propertyProviderDispatcher, primitivePropertyTypesManager,
                nestedPropertiesManager, environment, propertyProviderHelper, passwordDecryptionService);
        this.passwordEncryptionService = passwordEncryptionService;
        this.domibusPropertyWriteValidator = domibusPropertyWriteValidator;
        this.domibusConfigurationService = domibusConfigurationService;
        this.domibusLocalCacheService = domibusLocalCacheService;
        this.propertyChangeManager = propertyChangeManager;
        this.propertyOperationExecutor = propertyOperationExecutor;
    }

    @Override
    public void setProperty(Domain domain, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException {
        if (domain == null) {
            throw new DomibusPropertyException("Cannot call method with null domain");
        }
        propertyOperationExecutor.execute(domain, () -> setProperty(propertyName, propertyValue, broadcast));
    }

    @Override
    public void setBooleanProperty(Domain domain, String propertyName, Boolean propertyValue) throws DomibusPropertyException {
        setProperty(domain, propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setIntegerProperty(Domain domain, String propertyName, Integer propertyValue) throws DomibusPropertyException {
        setProperty(domain, propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setLongProperty(Domain domain, String propertyName, Long propertyValue) throws DomibusPropertyException {
        setProperty(domain, propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setDecimalProperty(Domain domain, String propertyName, Double propertyValue) throws DomibusPropertyException {
        setProperty(domain, propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setProperty(String propertyName, String propertyValue) throws DomibusPropertyException {
        setProperty(propertyName, propertyValue, true);
    }

    void setProperty(String propertyName, String propertyValue, boolean broadcast) {
        Domain currentDomain = propertyProviderHelper.getCurrentDomain();
        if (Strings.CS.equals(propertyValue, getProperty(propertyName))) {
            LOG.info("The property [{}] has already the value [{}] on domain [{}]; exiting.", propertyName, propertyValue, currentDomain);
            return;
        }
        domibusPropertyWriteValidator.validatePropertyWrite(propertyName, propertyValue);
        propertyValue = passwordEncryptionService.encryptPropertyIfApplicable(currentDomain, propertyName, propertyValue);
        propertyChangeManager.setInternalOrExternalProperty(currentDomain, propertyName, propertyValue, broadcast);
    }

    @Override
    public void setBooleanProperty(String propertyName, Boolean propertyValue) throws DomibusPropertyException {
        setProperty(propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setIntegerProperty(String propertyName, Integer propertyValue) throws DomibusPropertyException {
        setProperty(propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setLongProperty(String propertyName, Long propertyValue) throws DomibusPropertyException {
        setProperty(propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setDecimalProperty(String propertyName, Double propertyValue) throws DomibusPropertyException {
        setProperty(propertyName, getTypedPropertyValue(propertyValue));
    }

    @Override
    public void setProperty(Domain domain, String propertyName, String propertyValue) throws DomibusPropertyException {
        setProperty(domain, propertyName, propertyValue, true);
    }

    protected String getTypedPropertyValue(Object propertyValue) {
        return propertyValue == null ? null : String.valueOf(propertyValue);
    }

    @Override
    public void loadProperties(Domain domain) {
        String configurationFileName = domibusConfigurationService.getConfigurationFileName(domain);
        loadProperties(domain, configurationFileName);
    }

    @Override
    public void loadProperties(Domain domain, String propertiesFilePath) {
        if (StringUtils.isEmpty(propertiesFilePath)) {
            LOG.info("Exiting loading properties file for domain [{}] as properties file path is empty.", domain);
            return;
        }
        MutablePropertySources propertySources = environment.getPropertySources();

        LOG.debug("Loading properties file for domain [{}]: [{}]...", domain, propertiesFilePath);
        final DomibusConfigurationManagerSpi configurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        try (DomibusResource domibusResource = configurationProvider.getResource(propertiesFilePath, propertiesFilePath);
             InputStream inputStream = domibusResource.getInputStream()) {
            Properties properties = PropertiesFileDecoder.load(inputStream, DomibusResourceUtil.locationOf(domibusResource));
            String propertySourceName = getSourceName(propertiesFilePath);
            DomibusPropertiesPropertySource newPropertySource = new DomibusPropertiesPropertySource(propertySourceName, properties);
            propertySources.addAfter(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, newPropertySource);
        } catch (DomibusConfigurationManagerSpiException | IOException ex) {
            throw new ConfigurationException(String.format("Could not read properties file: [%s] for domain [%s]", propertiesFilePath, domain), ex);
        }

        //need this eviction since the load properties puts an empty value to domain title
        domibusLocalCacheService.evict(DomibusLocalCacheService.DOMIBUS_PROPERTY_CACHE, propertyProviderHelper.getCacheKeyValue(domain, globalPropertyMetadataManager.getPropertyMetadata(DOMAIN_TITLE)));
        globalPropertyMetadataManager.refreshMetadata();
        domibusLocalCacheService.clearCache(DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE);
        domain.setName(getDomainTitle(domain));
    }

    @Override
    public void removeProperties(Domain domain) {
        removeProperties(domain, domibusConfigurationService.getConfigurationFileName(domain));
    }

    @Override
    public void removeProperties(Domain domain, String propertiesFilePath) {
        if (StringUtils.isEmpty(propertiesFilePath)) {
            LOG.info("Exiting removing for domain [{}] as properties file path is empty.", domain);
            return;
        }
        MutablePropertySources propertySources = environment.getPropertySources();
        String configFile = domibusConfigurationService.getConfigLocation() + File.separator + propertiesFilePath;
        LOG.debug("Removing properties file for domain [{}]: [{}].", domain, configFile);
        String propertySourceName = getSourceName(configFile);
        propertySources.remove(propertySourceName);
        globalPropertyMetadataManager.refreshMetadata();
        domibusLocalCacheService.clearCache(DomibusLocalCacheService.DOMIBUS_PROPERTY_CACHE);
        domibusLocalCacheService.clearCache(DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE);
    }

    private String getSourceName(String configFile) {
        return new File(configFile).getName();
    }

    protected String getDomainTitle(Domain domain) {
        String domainTitle = getProperty(domain, DOMAIN_TITLE);
        if (StringUtils.isEmpty(domainTitle)) {
            domainTitle = domain.getCode();
        }
        if ((StringUtils.length(domainTitle) > DOMAIN_TITLE_MAX_LENGTH)) {
            LOG.warn("Cannot change domain title to [{}] because it is greater than the maximum allowed length [{}].", domainTitle, DOMAIN_TITLE_MAX_LENGTH);
            return StringUtils.left(domainTitle, 50);
        }

        return domainTitle;
    }
}
