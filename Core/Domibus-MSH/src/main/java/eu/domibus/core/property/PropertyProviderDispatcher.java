package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.util.ClassUtil;
import eu.domibus.core.cache.DomibusCacheKey;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Dispatches property reads to Core or external property managers and caches their values.
 * Write dispatch belongs to {@link PropertyChangeManager}, keeping startup readers independent of listeners.
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
public class PropertyProviderDispatcher {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertyProviderDispatcher.class);

    private final ClassUtil classUtil;

    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;

    private final PropertyRetrieveManager propertyRetrieveManager;

    private final PropertyProviderHelper propertyProviderHelper;

    private final DomibusCacheService domibusCacheService;

    public PropertyProviderDispatcher(GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                      PropertyRetrieveManager propertyRetrieveManager,
                                      ClassUtil classUtil,
                                      PropertyProviderHelper propertyProviderHelper,
                                      DomibusCacheService domibusCacheService) {
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.propertyRetrieveManager = propertyRetrieveManager;
        this.classUtil = classUtil;
        this.propertyProviderHelper = propertyProviderHelper;
        this.domibusCacheService = domibusCacheService;
    }

    public String getInternalOrExternalProperty(String propertyName, Domain domain) throws DomibusPropertyException {
        DomibusCacheKey.Property cacheKey = new DomibusCacheKey.Property(getCacheKeyValue(domain, propertyName));
        return domibusCacheService.getProperty(cacheKey, () -> getInternalOrExternalPropertyUncached(propertyName, domain));
    }

    private String getInternalOrExternalPropertyUncached(String propertyName, Domain domain) throws DomibusPropertyException {

        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (propMeta.isStoredGlobally()) {
            return getInternalPropertyValue(domain, propertyName);
        }

        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
        if (manager == null) {
            throw new DomibusPropertyException("Could not find manager for not globally stored property " + propertyName);
        }

        return getExternalPropertyValue(propertyName, domain, manager);
    }

    protected String getExternalPropertyValue(String propertyName, Domain domain, DomibusPropertyManagerExt manager) {
        if (domain == null) {
            LOG.debug("Getting property [{}] of manager [{}] without domain.", propertyName, manager);
            return getExternalModulePropertyValue(manager, propertyName);
        }
        LOG.debug("Getting property [{}] on domain [{}] of manager [{}].", propertyName, domain, manager);
        return manager.getKnownPropertyValue(domain.getCode(), propertyName);
    }

    protected String getInternalPropertyValue(Domain domain, String propertyName) {
        LOG.trace("Getting internal property [{}] on domain [{}].", propertyName, domain);
        return propertyRetrieveManager.getInternalProperty(domain, propertyName);
    }

    protected String getExternalModulePropertyValue(DomibusPropertyManagerExt propertyManager, String propertyName) {
        if (classUtil.isMethodDefined(propertyManager, "getKnownPropertyValue", new Class[]{String.class})) {
            LOG.trace("Calling getKnownPropertyValue(propertyName) method");
            return propertyManager.getKnownPropertyValue(propertyName);
        }
        String currentDomainCode = propertyProviderHelper.getCurrentDomainCode();
        LOG.trace("Going to call getKnownPropertyValue for current domain [{}] as property manager [{}] doesn't have the method without domain defined", currentDomainCode, propertyManager);
        return propertyManager.getKnownPropertyValue(currentDomainCode, propertyName);
    }

    // Used to build the explicit property cache key and by callers that need to inspect the cache directly.
    public String getCacheKeyValue(Domain domain, String propertyName) {
        return propertyProviderHelper.getCacheKeyValue(domain, globalPropertyMetadataManager.getPropertyMetadata(propertyName));
    }
}
