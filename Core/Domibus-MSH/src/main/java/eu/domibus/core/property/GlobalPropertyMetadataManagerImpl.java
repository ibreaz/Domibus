package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;

/**
 * Helper class involved in managing the property metadata of core or external property managers ( metadata integrator)
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
public class GlobalPropertyMetadataManagerImpl implements GlobalPropertyMetadataManager {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(GlobalPropertyMetadataManagerImpl.class);

    protected Map<String, DomibusPropertyMetadata> allPropertyMetadataMap;

    protected Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap;

    private volatile boolean coreMetadataLoaded = false;
    private volatile boolean fullMetadataLoaded = false;
    private final Object propertyMetadataMapLock = new Object();

    private final List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers;

    private final List<DomibusPropertyManagerExt> extPropertyManagers;

    private final DomibusPropertyMetadataMapper domibusPropertyMetadataMapper;

    private final NestedPropertiesManager nestedPropertiesManager;

    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    private final ComposablePropertyHelper composablePropertyHelper;

    @Autowired
    public GlobalPropertyMetadataManagerImpl(@Autowired(required = false) List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers,
                                             // needs to be lazy because we do have a conceptual cyclic dependency(and we do not control external modules):
                                             // PropertyProvider->GlobalPropertyMetadataManager->DomibusPropertyManagerExtX
                                             // ->DomibusPropertyExtServiceDelegateAbstract-DomibusPropertyServiceDelegate->DomibusPropertyProvider
                                             @Autowired(required = false) @Lazy List<DomibusPropertyManagerExt> extPropertyManagers,
                                             NestedPropertiesManager nestedPropertiesManager,
                                             DomibusPropertyMetadataMapper domibusPropertyMetadataMapper,
                                             ComposablePropertyMetadataResolver composablePropertyMetadataResolver,
                                             ComposablePropertyHelper composablePropertyHelper) {
        this.propertyMetadataManagers = propertyMetadataManagers;
        this.extPropertyManagers = extPropertyManagers;
        this.domibusPropertyMetadataMapper = domibusPropertyMetadataMapper;
        this.nestedPropertiesManager = nestedPropertiesManager;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
        this.composablePropertyHelper = composablePropertyHelper;
    }

    @Override
    public Map<String, DomibusPropertyMetadata> getAllProperties() {
        initializeFullMetadataIfNeeded();
        return allPropertyMetadataMap;
    }

    @Override
    public void refreshMetadata() {
        synchronized (propertyMetadataMapLock) {
            initializeMetadataLocked();
        }
    }

    @Override
    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE)
    public DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        loadPropertiesIfNotFound(propertyName);

        DomibusPropertyMetadata prop = allPropertyMetadataMap.get(propertyName);
        if (prop != null) {
            LOG.trace("Found property [{}], returning its metadata.", propertyName);
            return prop;
        }

        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);

            DomibusPropertyMetadata resolvedComposableChildMetadata = resolveComposableChildMetadata(propertyName);
            if (resolvedComposableChildMetadata != null) {
                allPropertyMetadataMap.put(propertyName, resolvedComposableChildMetadata);
                if (isInternalPropertyMetadata(resolvedComposableChildMetadata.getParent())) {
                    internalPropertyMetadataMap.put(propertyName, resolvedComposableChildMetadata);
                }
                LOG.trace("Resolved property metadata [{}] on-demand from composable child prototype.", propertyName);
                return resolvedComposableChildMetadata;
            }

            // if still not found, initialize metadata on-the-fly
            LOG.warn("Cannot find property metadata for property [{}]. Creating on-the-fly metadata for it.", propertyName);
            DomibusPropertyMetadata newProp = DomibusPropertyMetadata.getOnTheFlyProperty(propertyName);
            return clonePropertyMetadata(propertyName, newProp);
        }
    }

    @Override
    public DomibusPropertyManagerExt getManagerForProperty(String propertyName) throws DomibusPropertyException {
        loadPropertiesIfNotFound(propertyName);
        if (internalPropertyMetadataMap.containsKey(propertyName)) {
            LOG.trace("Property [{}] is internal, returning null as the manager (no external manager involved).", propertyName);
            return null;
        }

        DomibusPropertyMetadata resolvedPropertyMetadata = allPropertyMetadataMap.get(propertyName);
        Optional<DomibusPropertyManagerExt> found = extPropertyManagers.stream()
                .filter(manager -> managerHandlesProperty(manager, propertyName, resolvedPropertyMetadata))
                .findFirst();

        if (found.isPresent()) {
            LOG.trace("Property [{}] is external, returning its manager [{}].", propertyName, found.get());
            return found.get();
        }

        throw new DomibusPropertyException("Property " + propertyName + " could not be found anywhere.");
    }

    @Override
    public boolean hasKnownProperty(String propertyName) {
        return hasProperty(getAllProperties(), propertyName);
    }

    @Override
    public DomibusPropertyMetadata getComposableProperty(String propertyName) {
        return getComposablePropertyMetadata(getAllProperties(), propertyName);
    }

    @Override
    public void materializeComposableChildrenForSuffix(String parentPropertyName, String suffix) {
        String normalizedParentPropertyName = StringUtils.trimToNull(parentPropertyName);
        String normalizedSuffix = StringUtils.trimToNull(suffix);
        if (normalizedParentPropertyName == null || normalizedSuffix == null) {
            LOG.debug("Skipping explicit child metadata materialization because parent [{}] or suffix [{}] is blank.",
                    parentPropertyName, suffix);
            return;
        }

        synchronized (propertyMetadataMapLock) {
            DomibusPropertyMetadata parentMetadata = allPropertyMetadataMap.get(normalizedParentPropertyName);
            if (parentMetadata == null) {
                LOG.debug("Skipping explicit child metadata materialization because parent [{}] is not present in the metadata map.",
                        normalizedParentPropertyName);
                return;
            }

            composablePropertyHelper.materializeComposableChildrenForSuffix(allPropertyMetadataMap, internalPropertyMetadataMap,
                    parentMetadata, normalizedSuffix, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
        }
    }

    @Override
    public void materializeComposableChildrenForProperty(String propertyName) {
        DomibusPropertyMetadata propMeta = getPropertyMetadata(propertyName);
        if (propMeta == null || propMeta.getParent() == null) {
            return;
        }
        materializeComposableChildrenForSuffix(propMeta.getParentName(), getComposableSuffix(propMeta));
    }

    @Override
    public void removeComposableChildrenForSuffix(String parentPropertyName, String suffix) {
        String normalizedParentPropertyName = StringUtils.trimToNull(parentPropertyName);
        String normalizedSuffix = StringUtils.trimToNull(suffix);
        if (normalizedParentPropertyName == null || normalizedSuffix == null) {
            LOG.debug("Skipping explicit child metadata removal because parent [{}] or suffix [{}] is blank.",
                    parentPropertyName, suffix);
            return;
        }

        synchronized (propertyMetadataMapLock) {
            DomibusPropertyMetadata parentMetadata = allPropertyMetadataMap.get(normalizedParentPropertyName);
            if (parentMetadata == null) {
                LOG.debug("Skipping explicit child metadata removal because parent [{}] is not present in the metadata map.",
                        normalizedParentPropertyName);
                return;
            }

            // Concrete child metadata is shared; removal is safe only when no applicable scope still uses it.
            if (composablePropertyHelper.hasComposableSuffixInAnyDomain(parentMetadata, normalizedSuffix)) {
                LOG.debug("Keeping runtime child metadata for parent [{}] and suffix [{}] because nested properties still exist in another domain.",
                        normalizedParentPropertyName, normalizedSuffix);
                return;
            }

            List<String> propertyNamesToRemove = composablePropertyHelper.getMaterializedChildPropertyNamesForSuffix(
                    allPropertyMetadataMap, parentMetadata, normalizedSuffix);

            if (CollectionUtils.isEmpty(propertyNamesToRemove)) {
                LOG.debug("No runtime child metadata found for parent [{}] and suffix [{}] to remove.",
                        normalizedParentPropertyName, normalizedSuffix);
                return;
            }

            propertyNamesToRemove.forEach(allPropertyMetadataMap::remove);
            propertyNamesToRemove.forEach(internalPropertyMetadataMap::remove);
            LOG.debug("Removed [{}] runtime child metadata entries for parent [{}] and suffix [{}].",
                    propertyNamesToRemove.size(), normalizedParentPropertyName, normalizedSuffix);
        }
    }

    @Override
    public void removeComposableChildrenForProperty(String propertyName) {
        DomibusPropertyMetadata propMeta = getPropertyMetadata(propertyName);
        if (propMeta == null || propMeta.getParent() == null) {
            return;
        }
        removeComposableChildrenForSuffix(propMeta.getParentName(), getComposableSuffix(propMeta));
    }

    protected String getComposableSuffix(DomibusPropertyMetadata propMeta) {
        ComposableChildrenPattern pattern = propMeta.getParent().getComposableChildrenPattern();
        return pattern != null ? pattern.getDynamicKey(propMeta.getChildName(), NAME_SEPARATOR) : propMeta.getChildName();
    }

    protected boolean hasProperty(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        DomibusPropertyMetadata prop = map.get(propertyName);
        if (prop != null && !prop.isDynamicChild()) {
            LOG.trace("Found static property metadata [{}] in metadata map.", propertyName);
            return true;
        }
        // A dynamic entry may have been materialized by another domain; check the current scope.
        LOG.trace("Checking composable property existence for [{}] in current domain.", propertyName);
        return hasComposableProperty(map, propertyName);
    }

    /**
     * Checks whether a composable child is available in the current domain, or for global/super
     * usage when the domain context is null, including the fallback permitted by its metadata.
     * For {@link ComposableChildrenPattern#TEMPLATE_KEYED_CHILDREN}, one populated child makes its
     * declared siblings available even when they have no values. The shared metadata map alone
     * cannot establish existence.
     *
     * @param map          the shared property metadata
     * @param propertyName the name of the property
     * @return whether the child is available in the current scope
     */
    protected boolean hasComposableProperty(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);
            return composablePropertyHelper.hasComposableProperty(map, propertyName);
        }
    }

    protected DomibusPropertyMetadata getComposablePropertyMetadata(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        return composablePropertyHelper.getComposablePropertyMetadata(map, propertyName);
    }

    protected DomibusPropertyMetadata resolveComposableChildMetadata(String propertyName) {
        DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        if (parentMetadata == null) {
            LOG.debug("Cannot resolve composable child metadata for property [{}] because no composable parent metadata was found.", propertyName);
            return null;
        }

        return resolveComposableChildMetadata(parentMetadata, propertyName);
    }

    protected DomibusPropertyMetadata resolveComposableChildMetadata(DomibusPropertyMetadata parentMetadata, String propertyName) {
        return composablePropertyHelper.resolveComposableChildMetadata(allPropertyMetadataMap, parentMetadata,
                propertyName, this::clonePropertyMetadata);
    }

    /**
     * Resolves the declared child metadata for a concrete composable property, either via a
     * normalized relative child entry or via a placeholder-based prototype template.
     */
    protected DomibusPropertyMetadata getComposableChildPropertyMetadata(Map<String, DomibusPropertyMetadata> map,
                                                                         DomibusPropertyMetadata parentMetadata,
                                                                         String propertyName) {
        return composablePropertyHelper.getComposableChildPropertyMetadata(map, parentMetadata, propertyName);
    }

    protected DomibusPropertyMetadata findMatchingComposableChildPrototype(Map<String, DomibusPropertyMetadata> map,
                                                                           DomibusPropertyMetadata parentMetadata,
                                                                           String propertyName) {
        return composablePropertyHelper.findMatchingComposableChildPrototype(map, parentMetadata, propertyName);
    }

    /**
     * Determines whether an external property manager owns a property, either directly or through
     * one of its declared composable child prototypes.
     */
    protected boolean managerHandlesProperty(DomibusPropertyManagerExt manager, String propertyName, DomibusPropertyMetadata resolvedPropertyMetadata) {
        if (manager.hasKnownProperty(propertyName)) {
            LOG.trace("Manager [{}] handles property [{}] via exact known-property lookup.", manager.getClass().getName(), propertyName);
            return true;
        }

        if (resolvedPropertyMetadata == null) {
            LOG.trace("Manager [{}] does not handle property [{}] because resolved metadata is null.", manager.getClass().getName(), propertyName);
            return false;
        }

        boolean matchesComposablePrototype = composablePropertyMetadataResolver
                .findMatchingTemplate(manager.getKnownProperties().keySet(), propertyName)
                .isPresent();
        LOG.trace("Manager [{}] composable child prototype match for property [{}]: [{}].", manager.getClass().getName(), propertyName, matchesComposablePrototype);
        return matchesComposablePrototype;
    }

    /**
     * Initializes the metadata map with internal and/or external properties,
     * until the given property is found.
     *
     * @param propertyName the name of the property to search for
     * @implNote Initially, during the bean creation stage, only a few domibus-core properties are needed;
     * later on, the properties from all managers will be added to the map.
     */
    protected void loadPropertiesIfNotFound(String propertyName) {
        initializeCoreMetadataIfNeeded();
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            LOG.trace("Found property metadata [{}] in core metadata. Returning.", propertyName);
            return;
        }

        initializeFullMetadataIfNeeded();
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            LOG.trace("Found property metadata [{}] after full metadata initialization. Returning.", propertyName);
        }
    }

    protected void initializeCoreMetadataIfNeeded() {
        if (coreMetadataLoaded) {
            LOG.trace("Skipping core metadata initialization because it is already loaded.");
            return;
        }

        synchronized (propertyMetadataMapLock) {
            if (coreMetadataLoaded) {
                LOG.trace("Skipping core metadata initialization inside lock because it is already loaded.");
                return;
            }

            initializeCoreMetadataLocked();
        }
    }

    protected void initializeFullMetadataIfNeeded() {
        if (fullMetadataLoaded) {
            LOG.trace("Skipping full metadata initialization because it is already loaded.");
            return;
        }

        synchronized (propertyMetadataMapLock) {
            if (fullMetadataLoaded) {
                LOG.trace("Skipping full metadata initialization inside lock because it is already loaded.");
                return;
            }

            initializeMetadataLocked();
        }
    }

    protected void initializeCoreMetadataLocked() {
        LOG.trace("Initializing core property metadata only.");
        loadInternalProperties();
        coreMetadataLoaded = true;
    }

    protected void initializeMetadataLocked() {
        LOG.trace("Initializing property metadata for internal and external managers.");
        loadInternalProperties();
        loadExternalProperties();
        materializeComposableRuntimeMetadata();
        coreMetadataLoaded = true;
        fullMetadataLoaded = true;
        LOG.trace("Finished loading property metadata for internal and external property managers.");
    }

    protected void loadInternalProperties() {
        // concurrent maps: the property listing iterates them while other threads add composable children resolved on demand
        allPropertyMetadataMap = new ConcurrentHashMap<>();
        internalPropertyMetadataMap = new ConcurrentHashMap<>();

        propertyMetadataManagers.forEach(propertyManager -> loadProperties(propertyManager, propertyManager.toString()));
    }

    /**
     * Materializes all runtime child properties for composable parents that declare child prototypes
     * and already have nested values in the backing property bag.
     */
    protected void materializeComposableRuntimeMetadata() {
        composablePropertyHelper.materializeComposableRuntimeMetadata(allPropertyMetadataMap, internalPropertyMetadataMap,
                this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void materializeComposableParentRuntimeMetadata(DomibusPropertyMetadata parentMetadata) {
        composablePropertyHelper.materializeComposableParentRuntimeMetadata(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void loadExternalProperties() {
        extPropertyManagers.forEach(this::loadExternalProperties);
    }

    protected void loadExternalProperties(DomibusPropertyManagerExt propertyManager) {
        LOG.trace("Loading property metadata for [{}] external property manager.", propertyManager);
        for (Map.Entry<String, DomibusPropertyMetadataDTO> entry : propertyManager.getKnownProperties().entrySet()) {
            DomibusPropertyMetadataDTO extProp = entry.getValue();
            DomibusPropertyMetadata domibusProp = domibusPropertyMetadataMapper.propertyMetadataDTOTopropertyMetadata(extProp);
            if (isMetadataMissing(entry.getKey(), domibusProp)) {
                continue;
            }
            allPropertyMetadataMap.put(entry.getKey(), normalizeLoadedPropertyMetadata(entry.getKey(), domibusProp));
        }
        composablePropertyHelper.normalizeComposableChildMetadata(allPropertyMetadataMap);
    }

    protected void loadProperties(DomibusPropertyMetadataManagerSPI propertyManager, String managerName) {
        LOG.trace("Loading property metadata for [{}] property manager.", managerName);
        for (Map.Entry<String, DomibusPropertyMetadata> entry : propertyManager.getKnownProperties().entrySet()) {
            if (isMetadataMissing(entry.getKey(), entry.getValue())) {
                continue;
            }
            DomibusPropertyMetadata prop = normalizeLoadedPropertyMetadata(entry.getKey(), entry.getValue());
            allPropertyMetadataMap.put(entry.getKey(), prop);
            internalPropertyMetadataMap.put(entry.getKey(), prop);
        }
    }

    /**
     * Tells whether a property manager declared the property without metadata, logging it if so. Such a property is
     * left out, because the concurrent metadata maps cannot hold null values.
     * <p>
     * Leaving it out changes nothing for a Domibus that starts: a null entry was never usable. At every start-up,
     * {@link DomibusPropertyValidatorService#validatePropertiesPasswordPolicy()} reads the type of every entry; it
     * failed with a NullPointerException on a null one, which shut Domibus down, and the property listing failed the
     * same way. The property managers shipped with Domibus build their metadata with {@code Collectors.toMap}, which
     * rejects null values, so only a custom property manager can get here.
     */
    protected boolean isMetadataMissing(String propertyName, DomibusPropertyMetadata propertyMetadata) {
        if (propertyMetadata != null) {
            return false;
        }
        LOG.warn("Ignoring property [{}] because its property manager declares no metadata for it.", propertyName);
        return true;
    }

    protected DomibusPropertyMetadata normalizeLoadedPropertyMetadata(String propertyName, DomibusPropertyMetadata propertyMetadata) {
        if (propertyMetadata == null) {
            return null;
        }
        if (propertyMetadata.getParent() == null || StringUtils.equals(propertyMetadata.getName(), propertyName)) {
            return propertyMetadata;
        }
        return clonePropertyMetadata(propertyName, propertyMetadata);
    }

    protected DomibusPropertyMetadata clonePropertyMetadata(String propertyName, DomibusPropertyMetadata propMeta) {
        DomibusPropertyMetadata newPropMeta = new DomibusPropertyMetadata(propertyName, propMeta);
        LOG.trace("Cloned property metadata from [{}] to [{}].", propMeta.getQualifiedName(), propertyName);
        return newPropMeta;
    }

    protected boolean isInternalPropertyMetadata(DomibusPropertyMetadata propertyMetadata) {
        if (propertyMetadata == null) {
            LOG.trace("Property metadata is not internal because it is null.");
            return false;
        }

        boolean internalPropertyMetadata = internalPropertyMetadataMap.containsKey(propertyMetadata.getQualifiedName());
        LOG.trace("Property metadata [{}] is internal: [{}].", propertyMetadata.getQualifiedName(), internalPropertyMetadata);
        return internalPropertyMetadata;
    }

}
