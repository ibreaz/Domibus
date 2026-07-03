package eu.domibus.ext.services;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * @author Ion Perpegel
 * @since 4.2
 * <p>
 * Abstract class that implements DomibusPropertyManagerExt and delegates its methods to DomibusPropertyExtService
 * Used to derive external property managers that delegate to Domibus property manager. Ex: JmsPluginPropertyManager, DSS PropertyManager
 */
public abstract class DomibusPropertyExtServiceDelegateAbstract implements DomibusPropertyManagerExt {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyExtServiceDelegateAbstract.class);

    @Autowired
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Autowired
    protected DomainExtService domainExtService;

    @Autowired
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    @Autowired
    protected ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    public abstract Map<String, DomibusPropertyMetadataDTO> getKnownProperties();

    @Override
    public String getKnownPropertyValue(String propertyName) {
        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider.", propertyName);
            return domibusPropertyExtService.getProperty(propertyName);
        }
        if (propMeta.isStoredGlobally()) {
            return domibusPropertyExtService.getProperty(propertyName);
        }

        LOG.trace("Property [{}] is not stored globally so onGetLocalPropertyValue is called.", propertyName);
        return onGetLocalPropertyValue(propertyName);
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param propertyName the name of the property
     * @return the property value
     */
    protected String onGetLocalPropertyValue(String propertyName) {
        LOG.warn("Property [{}] is not stored globally and not handled locally so null was returned.", propertyName);
        return null;
    }

    @Override
    public Integer getKnownIntegerPropertyValue(String propertyName) {
        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider.", propertyName);
            return domibusPropertyExtService.getIntegerProperty(propertyName);
        }
        if (propMeta.isStoredGlobally()) {
            return domibusPropertyExtService.getIntegerProperty(propertyName);
        }

        LOG.trace("Property [{}] is not stored globally so onGetLocalIntegerPropertyValue is called.", propertyName);
        return onGetLocalIntegerPropertyValue(propertyName, propMeta);
    }

    @Override
    public Boolean getKnownBooleanPropertyValue(String propertyName) {
        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider.", propertyName);
            return domibusPropertyExtService.getBooleanProperty(propertyName);
        }
        if (propMeta.isStoredGlobally()) {
            return domibusPropertyExtService.getBooleanProperty(propertyName);
        }

        LOG.trace("Property [{}] is not stored globally so onGetLocalBooleanPropertyValue is called.", propertyName);
        return onGetLocalBooleanPropertyValue(propertyName, propMeta);
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param propertyName the name of the property
     * @param propMeta     the property metadata
     * @return the property value
     */
    protected Integer onGetLocalIntegerPropertyValue(String propertyName, DomibusPropertyMetadataDTO propMeta) {
        LOG.warn("Property [{}] is not stored globally and not handled locally so 0 was returned.", propertyName);
        return 0;
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param propertyName the name of the property
     * @param propMeta     the property metadata
     * @return the property value
     */
    protected Boolean onGetLocalBooleanPropertyValue(String propertyName, DomibusPropertyMetadataDTO propMeta) {
        LOG.warn("Property [{}] is not stored globally and not handled locally so 'null' was returned.", propertyName);
        return null;
    }

    @Override
    public String getKnownPropertyValue(String domainCode, String propertyName) {
        if (domainCode == null) {
            throw new DomibusPropertyExtException("Cannot get a property value for a null domain code.");
        }
        final DomainDTO domain = domainExtService.getDomain(domainCode);
        if (domain == null) {
            throw new DomibusPropertyExtException("Could not find domain with code " + domainCode);
        }

        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider on domain [{}].", propertyName, domainCode);
            return domibusPropertyExtService.getProperty(domain, propertyName);
        }
        if (propMeta.isStoredGlobally()) {
            return domibusPropertyExtService.getProperty(domain, propertyName);
        }

        LOG.trace("Property [{}] is not stored globally so onGetLocalPropertyValue is called.", propertyName);
        return onGetLocalPropertyValue(domainCode, propertyName);
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param domainCode   the name of the domain
     * @param propertyName the name of the property
     * @return the property value
     */
    protected String onGetLocalPropertyValue(String domainCode, String propertyName) {
        LOG.warn("Property [{}] is not stored globally and not handled locally for domain [{}] so null was returned.", propertyName, domainCode);
        return null;
    }

    @Override
    public void setKnownPropertyValue(String domainCode, String propertyName, String propertyValue, boolean broadcast) {
        setKnownDomainPropertyValue(domainCode, propertyName, propertyValue, broadcast,
                (domain, name, value, shouldBroadcast) -> domibusPropertyExtService.setProperty(domain, name, value, shouldBroadcast));
    }

    @Override
    public void setKnownBooleanPropertyValue(String domainCode, String propertyName, Boolean propertyValue, boolean broadcast) {
        setKnownDomainPropertyValue(domainCode, propertyName, propertyValue, broadcast,
                (domain, name, value, shouldBroadcast) -> domibusPropertyExtService.setBooleanProperty(domain, name, value, shouldBroadcast));
    }

    @Override
    public void setKnownIntegerPropertyValue(String domainCode, String propertyName, Integer propertyValue, boolean broadcast) {
        setKnownDomainPropertyValue(domainCode, propertyName, propertyValue, broadcast,
                (domain, name, value, shouldBroadcast) -> domibusPropertyExtService.setIntegerProperty(domain, name, value, shouldBroadcast));
    }

    @Override
    public void setKnownLongPropertyValue(String domainCode, String propertyName, Long propertyValue, boolean broadcast) {
        setKnownDomainPropertyValue(domainCode, propertyName, propertyValue, broadcast,
                (domain, name, value, shouldBroadcast) -> domibusPropertyExtService.setLongProperty(domain, name, value, shouldBroadcast));
    }

    @Override
    public void setKnownDecimalPropertyValue(String domainCode, String propertyName, Double propertyValue, boolean broadcast) {
        setKnownDomainPropertyValue(domainCode, propertyName, propertyValue, broadcast,
                (domain, name, value, shouldBroadcast) -> domibusPropertyExtService.setDecimalProperty(domain, name, value, shouldBroadcast));
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param domainCode    the code of the domain
     * @param propertyName  the name of the property
     * @param propertyValue the value of the property
     */
    protected void onSetLocalPropertyValue(String domainCode, String propertyName, String propertyValue, boolean broadcast) {
        LOG.warn("Property [{}] is not stored globally and not handled locally.", propertyName);
    }

    @Override
    public void setKnownPropertyValue(String propertyName, String propertyValue) {
        setKnownGlobalPropertyValue(propertyName, propertyValue,
                (name, value) -> domibusPropertyExtService.setProperty(name, value));
    }

    @Override
    public void setKnownBooleanPropertyValue(String propertyName, Boolean propertyValue) {
        setKnownGlobalPropertyValue(propertyName, propertyValue,
                (name, value) -> domibusPropertyExtService.setBooleanProperty(name, value));
    }

    @Override
    public void setKnownIntegerPropertyValue(String propertyName, Integer propertyValue) {
        setKnownGlobalPropertyValue(propertyName, propertyValue,
                (name, value) -> domibusPropertyExtService.setIntegerProperty(name, value));
    }

    @Override
    public void setKnownLongPropertyValue(String propertyName, Long propertyValue) {
        setKnownGlobalPropertyValue(propertyName, propertyValue,
                (name, value) -> domibusPropertyExtService.setLongProperty(name, value));
    }

    @Override
    public void setKnownDecimalPropertyValue(String propertyName, Double propertyValue) {
        setKnownGlobalPropertyValue(propertyName, propertyValue,
                (name, value) -> domibusPropertyExtService.setDecimalProperty(name, value));
    }

    protected abstract String getPropertiesFileName();

    protected String getModulePropertiesHome() {
        return PLUGINS_CONFIG_HOME;
    }

    @Override
    public String getConfigurationFileName() {
        return getModulePropertiesHome() + "/" + getPropertiesFileName();
    }

    @Override
    public Optional<String> getConfigurationFileName(DomainDTO domain) {
        if (domain == null) {
            throw new DomibusPropertyExtException("Domain cannot be null. Call the method without the domain if this is the intention.");
        }

        if (domibusPropertyExtService.isSingleTenantAware()) {
            throw new DomibusPropertyExtException("PLease call the method without the domain ST mode");
        }

        String propertyFileName = getDomainConfigurationFileName(domain);
        LOG.debug("Using property file [{}]", propertyFileName);
        return Optional.of(propertyFileName);
    }

    protected final String getDomainConfigurationFileName(DomainDTO domain) {
        return getModulePropertiesHome() + File.separator + DOMAINS_HOME + File.separator + domain.getCode() +
                File.separator + domain.getCode() + '-' + getPropertiesFileName();
    }

    @Override
    public void loadProperties(DomainDTO domain) {
        Optional<String> propFileName = getConfigurationFileName(domain);
        if (!propFileName.isPresent()) {
            LOG.info("No property file name provided for domain [{}]. Exiting.", domain);
            return;
        }
        domibusPropertyExtService.loadProperties(domain, propFileName.get());
    }

    @Override
    public void removeProperties(DomainDTO domain) {
        Optional<String> propFileName = getConfigurationFileName(domain);
        if (!propFileName.isPresent()) {
            LOG.info("No property file name provided for domain [{}]. Exiting.", domain);
            return;
        }
        domibusPropertyExtService.removeProperties(domain, propFileName.get());
    }

    /**
     * Method called for a locally stored property; should be overridden by derived classes for all locally stored properties
     *
     * @param propertyName  the name of the property
     * @param propertyValue the value of the property
     */
    protected void onSetLocalPropertyValue(String propertyName, String propertyValue) {
        LOG.warn("Property [{}] is not stored globally and not handled locally.", propertyName);
    }

    protected <T> void setKnownGlobalPropertyValue(String propertyName, T propertyValue, BiConsumer<String, T> globalSetter) {
        String stringValue = toPropertyValue(propertyValue);
        if (Objects.equals(getKnownPropertyValue(propertyName), stringValue)) {
            LOG.info("The property [{}] has already the value [{}]; exiting.", propertyName, propertyValue);
            return;
        }

        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider.", propertyName);
            globalSetter.accept(propertyName, propertyValue);
            return;
        }
        if (propMeta.isStoredGlobally()) {
            globalSetter.accept(propertyName, propertyValue);
            return;
        }

        LOG.debug("Property [{}] is not stored globally so onSetLocalPropertyValue is called.", propertyName);
        onSetLocalPropertyValue(propertyName, stringValue);
    }

    protected <T> void setKnownDomainPropertyValue(String domainCode, String propertyName, T propertyValue, boolean broadcast,
                                                   DomainPropertyValueSetter<T> domainSetter) {
        String stringValue = toPropertyValue(propertyValue);
        if (Objects.equals(getKnownPropertyValue(domainCode, propertyName), stringValue)) {
            LOG.info("The property [{}] has already the value [{}] on domain [{}]; exiting.", propertyName, propertyValue, domainCode);
            return;
        }

        DomibusPropertyMetadataDTO propMeta = getPropertyMetadataSafely(propertyName);
        if (propMeta == null) {
            LOG.warn("Metadata not found for property [{}] so we fallback to core property provider on domain [{}].", propertyName, domainCode);
            domainSetter.set(domainExtService.getDomain(domainCode), propertyName, propertyValue, broadcast);
            return;
        }
        if (propMeta.isStoredGlobally()) {
            domainSetter.set(domainExtService.getDomain(domainCode), propertyName, propertyValue, broadcast);
            return;
        }

        LOG.debug("Property [{}] is not stored globally so onSetLocalPropertyValue is called.", propertyName);
        onSetLocalPropertyValue(domainCode, propertyName, stringValue, broadcast);
    }

    protected String toPropertyValue(Object propertyValue) {
        return propertyValue == null ? null : String.valueOf(propertyValue);
    }

    @FunctionalInterface
    protected interface DomainPropertyValueSetter<T> {
        void set(DomainDTO domain, String propertyName, T propertyValue, boolean broadcast);
    }

    @Override
    public boolean hasKnownProperty(String name) {
        if (getKnownProperties().containsKey(name)) {
            LOG.debug("Property [{}] found by exact known-properties lookup.", name);
            return true;
        }

        DomibusPropertyMetadataDTO composableMetadata = getComposablePropertyMetadata(name);
        if (composableMetadata != null) {
            LOG.debug("Property [{}] found by composable metadata lookup.", name);
            return true;
        }

        LOG.debug("Property [{}] not found in exact or composable known-properties lookup.", name);
        return false;
    }

    protected DomibusPropertyMetadataDTO getPropertyMetadataIfExists(String propertyName) {
        checkPropertyExists(propertyName);
        return getPropertyMetadataSafely(propertyName);
    }

    protected DomibusPropertyMetadataDTO getPropertyMetadataSafely(String propertyName) {
        DomibusPropertyMetadataDTO exactMetadata = getKnownProperties().get(propertyName);
        if (exactMetadata != null) {
            LOG.debug("Returning exact metadata for property [{}].", propertyName);
            return exactMetadata;
        }

        DomibusPropertyMetadataDTO composableMetadata = getComposablePropertyMetadata(propertyName);
        if (composableMetadata != null) {
            LOG.debug("Returning composable metadata for property [{}].", propertyName);
            return composableMetadata;
        }

        LOG.debug("No metadata found for property [{}].", propertyName);
        return null;
    }

    protected DomibusPropertyMetadataDTO getComposablePropertyMetadata(String propertyName) {
        return composablePropertyMetadataResolver.getMatchingValue(getKnownProperties(), propertyName);
    }

    protected void checkPropertyExists(String propertyName) {
        if (!hasKnownProperty(propertyName)) {
            throw new DomibusPropertyExtException("Unknown property: " + propertyName);
        }
    }

}
