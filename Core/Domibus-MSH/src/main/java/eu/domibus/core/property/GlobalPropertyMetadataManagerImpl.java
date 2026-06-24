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

    private final ComposablePropertyMetadataHelper composablePropertyMetadataHelper;

    @Autowired
    public GlobalPropertyMetadataManagerImpl(@Autowired(required = false) List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers,
                                             // needs to be lazy because we do have a conceptual cyclic dependency(and we do not control external modules):
                                             // PropertyProvider->GlobalPropertyMetadataManager->DomibusPropertyManagerExtX
                                             // ->DomibusPropertyExtServiceDelegateAbstract-DomibusPropertyServiceDelegate->DomibusPropertyProvider
                                             @Autowired(required = false) @Lazy List<DomibusPropertyManagerExt> extPropertyManagers,
                                             NestedPropertiesManager nestedPropertiesManager,
                                             DomibusPropertyMetadataMapper domibusPropertyMetadataMapper,
                                             ComposablePropertyMetadataResolver composablePropertyMetadataResolver,
                                             ComposablePropertyMetadataHelper composablePropertyMetadataHelper) {
        this.propertyMetadataManagers = propertyMetadataManagers;
        this.extPropertyManagers = extPropertyManagers;
        this.domibusPropertyMetadataMapper = domibusPropertyMetadataMapper;
        this.nestedPropertiesManager = nestedPropertiesManager;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
        this.composablePropertyMetadataHelper = composablePropertyMetadataHelper;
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
    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE, key = "#propertyName")
    public DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        loadPropertiesIfNotFound(propertyName);

        DomibusPropertyMetadata prop = allPropertyMetadataMap.get(propertyName);
        if (prop != null) {
            LOG.trace("Found property [{}], returning its metadata.", propertyName);
            return prop;
        }

        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);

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
        return getAllProperties().containsKey(propertyName);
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

        String materializationAnchorProperty = normalizedParentPropertyName + NAME_SEPARATOR + normalizedSuffix;
        LOG.debug("Materializing explicit child metadata for parent [{}] and suffix [{}] using anchor property [{}].",
                normalizedParentPropertyName, normalizedSuffix, materializationAnchorProperty);
    materializeKnownProperty(materializationAnchorProperty);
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
            List<String> propertyNamesToRemove = allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isChildProperty)
                .filter(propertyMetadata -> StringUtils.equals(normalizedParentPropertyName, propertyMetadata.getParentName()))
                .filter(propertyMetadata -> StringUtils.equals(propertyMetadata.getChildName(), normalizedSuffix)
                    || StringUtils.startsWith(propertyMetadata.getChildName(), normalizedSuffix + NAME_SEPARATOR))
                .map(DomibusPropertyMetadata::getName)
                .distinct()
                .collect(Collectors.toList());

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

    protected boolean hasProperty(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        return map.containsKey(propertyName)
                || hasComposableProperty(map, propertyName);
    }

    /**
     * Checks if the given property name corresponds to a composable property with a declared value in property bag
     *
     * @param map          the map with proerty metadata
     * @param propertyName the name of the property
     * @return true if it is
     */
    protected boolean hasComposableProperty(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);
            return composablePropertyMetadataHelper.hasComposableProperty(map, propertyName);
        }
    }

    protected DomibusPropertyMetadata getComposablePropertyMetadata(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        return composablePropertyMetadataHelper.getComposablePropertyMetadata(map, propertyName);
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
        return composablePropertyMetadataHelper.resolveComposableChildMetadata(allPropertyMetadataMap, parentMetadata,
                propertyName, this::clonePropertyMetadata);
    }

    /**
     * Resolves the declared child metadata for a concrete composable property, either via a
     * normalized relative child entry or via a placeholder-based prototype template.
     */
    protected DomibusPropertyMetadata getComposableChildPropertyMetadata(Map<String, DomibusPropertyMetadata> map,
                                                                         DomibusPropertyMetadata parentMetadata,
                                                                         String propertyName) {
        return composablePropertyMetadataHelper.getComposableChildPropertyMetadata(map, parentMetadata, propertyName);
    }

    protected DomibusPropertyMetadata findMatchingComposableChildPrototype(Map<String, DomibusPropertyMetadata> map,
                                                                           DomibusPropertyMetadata parentMetadata,
                                                                           String propertyName) {
        return composablePropertyMetadataHelper.findMatchingComposableChildPrototype(map, parentMetadata, propertyName);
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
        allPropertyMetadataMap = new HashMap<>();
        internalPropertyMetadataMap = new HashMap<>();

        propertyMetadataManagers.forEach(propertyManager -> loadProperties(propertyManager, propertyManager.toString()));
    }

    /**
     * Materializes all runtime child properties for composable parents that declare child prototypes
     * and already have nested values in the backing property bag.
     */
    protected void materializeComposableRuntimeMetadata() {
        composablePropertyMetadataHelper.materializeComposableRuntimeMetadata(allPropertyMetadataMap, internalPropertyMetadataMap,
                this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void materializeComposableParentRuntimeMetadata(DomibusPropertyMetadata parentMetadata) {
        composablePropertyMetadataHelper.materializeComposableParentRuntimeMetadata(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void materializeTemplateKeyedConcreteChildProperties(DomibusPropertyMetadata parentMetadata, String concreteKey) {
        composablePropertyMetadataHelper.materializeTemplateKeyedConcreteChildProperties(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, concreteKey, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void materializeTemplateKeyedFamilyForDynamicKey(DomibusPropertyMetadata parentMetadata, String dynamicKey) {
        composablePropertyMetadataHelper.materializeTemplateKeyedFamilyForDynamicKey(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, dynamicKey, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    /**
     * Creates and stores one concrete child metadata entry from a declared child prototype and a
     * runtime-discovered nested property name.
     */
    protected void materializeComposableChildProperty(DomibusPropertyMetadata parentMetadata, String nestedProperty) {
        composablePropertyMetadataHelper.materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, nestedProperty, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected void materializeComposableConcreteKeyedProperty(DomibusPropertyMetadata parentMetadata, String concreteKey) {
        composablePropertyMetadataHelper.materializeComposableConcreteKeyedProperty(allPropertyMetadataMap, internalPropertyMetadataMap,
                parentMetadata, concreteKey, this::isInternalPropertyMetadata, this::clonePropertyMetadata);
    }

    protected List<DomibusPropertyMetadata> getDeclaredComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        return composablePropertyMetadataHelper.getDeclaredComposableChildPrototypes(allPropertyMetadataMap, parentMetadata);
    }

    protected List<DomibusPropertyMetadata> getExplicitComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        return composablePropertyMetadataHelper.getExplicitComposableChildPrototypes(allPropertyMetadataMap, parentMetadata);
    }

    protected String buildStaticChildPropertyName(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata childMetadata) {
        return composablePropertyMetadataHelper.buildStaticChildPropertyName(parentMetadata, childMetadata);
    }

    protected String buildTemplateKeyedNestedPropertyName(String dynamicKey, String childPrototypeName) {
        return composablePropertyMetadataHelper.buildTemplateKeyedNestedPropertyName(dynamicKey, childPrototypeName);
    }

    protected String getTemplateKeyedDynamicKey(String nestedProperty) {
        return composablePropertyMetadataHelper.getTemplateKeyedDynamicKey(nestedProperty);
    }

    /**
     * Treats a metadata entry as a declared child prototype when it is either explicitly linked to
     * the parent or declared as a placeholder-based child template below that parent.
     */
    protected boolean isDeclaredComposableChildPrototype(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata propertyMetadata) {
        return composablePropertyMetadataHelper.isDeclaredComposableChildPrototype(parentMetadata, propertyMetadata);
    }

    protected void loadExternalProperties() {
        extPropertyManagers.forEach(this::loadExternalProperties);
    }

    protected void loadExternalProperties(DomibusPropertyManagerExt propertyManager) {
        LOG.trace("Loading property metadata for [{}] external property manager.", propertyManager);
        for (Map.Entry<String, DomibusPropertyMetadataDTO> entry : propertyManager.getKnownProperties().entrySet()) {
            DomibusPropertyMetadataDTO extProp = entry.getValue();
            DomibusPropertyMetadata domibusProp = domibusPropertyMetadataMapper.propertyMetadataDTOTopropertyMetadata(extProp);
            allPropertyMetadataMap.put(entry.getKey(), normalizeLoadedPropertyMetadata(entry.getKey(), domibusProp));
        }
        normalizeComposableChildMetadata(allPropertyMetadataMap);
    }

    protected void loadProperties(DomibusPropertyMetadataManagerSPI propertyManager, String managerName) {
        LOG.trace("Loading property metadata for [{}] property manager.", managerName);
        for (Map.Entry<String, DomibusPropertyMetadata> entry : propertyManager.getKnownProperties().entrySet()) {
            DomibusPropertyMetadata prop = normalizeLoadedPropertyMetadata(entry.getKey(), entry.getValue());
            allPropertyMetadataMap.put(entry.getKey(), prop);
            internalPropertyMetadataMap.put(entry.getKey(), prop);
        }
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

    protected void normalizeComposableChildMetadata(Map<String, DomibusPropertyMetadata> map) {
        composablePropertyMetadataHelper.normalizeComposableChildMetadata(map);
    }

    protected String getDeclaredChildNameForNormalization(DomibusPropertyMetadata parentMetadata, String propertyName) {
        return composablePropertyMetadataHelper.getDeclaredChildNameForNormalization(parentMetadata, propertyName);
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
