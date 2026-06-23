package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.annotation.PostConstruct;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;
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

    private volatile boolean internalPropertiesLoaded = false;
    private volatile boolean externalPropertiesLoaded = false;
    private final Object propertyMetadataMapLock = new Object();

    private final List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers;

    private final List<DomibusPropertyManagerExt> extPropertyManagers;

    private final DomibusPropertyMetadataMapper domibusPropertyMetadataMapper;

    private final NestedPropertiesManager nestedPropertiesManager;

    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    public GlobalPropertyMetadataManagerImpl(@Autowired(required = false) List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers,
                                             // needs to be lazy because we do have a conceptual cyclic dependency(and we do not control external modules):
                                             // PropertyProvider->GlobalPropertyMetadataManager->DomibusPropertyManagerExtX
                                             // ->DomibusPropertyExtServiceDelegateAbstract-DomibusPropertyServiceDelegate->DomibusPropertyProvider
                                             @Autowired(required = false) @Lazy List<DomibusPropertyManagerExt> extPropertyManagers,
                                             NestedPropertiesManager nestedPropertiesManager,
                                             DomibusPropertyMetadataMapper domibusPropertyMetadataMapper,
                                             ComposablePropertyMetadataResolver composablePropertyMetadataResolver) {
        this.propertyMetadataManagers = propertyMetadataManagers;
        this.extPropertyManagers = extPropertyManagers;
        this.domibusPropertyMetadataMapper = domibusPropertyMetadataMapper;
        this.nestedPropertiesManager = nestedPropertiesManager;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
    }

    @PostConstruct
    protected void initializePropertyMetadata() {
        loadInternalPropertiesIfNeeded();
    }

    @Override
    public Map<String, DomibusPropertyMetadata> getAllProperties() {
        loadInternalPropertiesIfNeeded();
        loadExternalPropertiesIfNeeded();
        return allPropertyMetadataMap;
    }

    @Override
    public void refreshMetadata() {
        synchronized (propertyMetadataMapLock) {
            boolean reloadExternalProperties = externalPropertiesLoaded;

            loadInternalProperties();
            internalPropertiesLoaded = true;

            if (reloadExternalProperties) {
                loadExternalProperties();
                externalPropertiesLoaded = true;
            }
        }
    }

    @Override
    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE, key = "#propertyName")
    public DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        loadPropertiesIfNotFound(propertyName);

        DomibusPropertyMetadata prop = allPropertyMetadataMap.get(propertyName);
        if (prop != null) {
            if (prop.getParent() != null && !StringUtils.equals(prop.getName(), propertyName)) {
                DomibusPropertyMetadata normalizedChildProperty = clonePropertyMetadata(propertyName, prop);
                normalizedChildProperty.setComposable(false);
                return normalizedChildProperty;
            }
            LOG.trace("Found property [{}], returning its metadata.", propertyName);
            return prop;
        }

        DomibusPropertyMetadata composableChildMetadata = resolveComposableChildMetadata(propertyName);
        if (composableChildMetadata != null) {
            LOG.trace("Resolved exact composable child metadata for property [{}] from declared template.", propertyName);
            return composableChildMetadata;
        }

        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);

            composableChildMetadata = resolveComposableChildMetadata(propertyName);
            if (composableChildMetadata != null) {
                LOG.trace("Resolved exact composable child metadata for property [{}] from declared template after acquiring lock.", propertyName);
                return composableChildMetadata;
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
        if (hasProperty(internalPropertyMetadataMap, propertyName)) {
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
        loadPropertiesIfNotFound(propertyName);
        return allPropertyMetadataMap.containsKey(propertyName);
    }

    @Override
    public DomibusPropertyMetadata materializeKnownProperty(String propertyName) {
        loadPropertiesIfNotFound(propertyName);

        synchronized (propertyMetadataMapLock) {
            DomibusPropertyMetadata existingProperty = allPropertyMetadataMap.get(propertyName);
            if (existingProperty != null) {
                return existingProperty;
            }

            DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
            if (parentMetadata == null) {
                return null;
            }

            String nestedProperty = getDeclaredChildNameForNormalization(parentMetadata, propertyName);
            if (StringUtils.isBlank(nestedProperty)) {
                return null;
            }

            DomibusPropertyMetadata.ComposableChildrenPattern parentKind = classifyComposableParent(parentMetadata);
            if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN) {
                materializeTemplateKeyedFamilyForDynamicKey(parentMetadata, getTemplateKeyedDynamicKey(nestedProperty));
            } else if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE) {
                materializeDirectLeafTemplateProperty(parentMetadata, nestedProperty);
            } else if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_CHILDREN) {
                materializeComposableChildProperty(parentMetadata, nestedProperty);
            }

            return allPropertyMetadataMap.get(propertyName);
        }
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
            DomibusPropertyMetadata propMeta = getComposablePropertyMetadata(map, propertyName);
            if (propMeta == null) {
                LOG.trace("Could not find composable property metadata for [{}].", propertyName);
                return false;
            }

            DomibusPropertyMetadata childPrototype = getComposableChildPropertyMetadata(map, propMeta, propertyName);
            if (childPrototype != null) {
                LOG.trace("Composable child prototype match for [{}] under parent [{}].", propertyName, propMeta.getName());
                return true;
            }

            List<String> props = nestedPropertiesManager.getNestedProperties(propMeta);
            if (CollectionUtils.isEmpty(props)) {
                LOG.trace("Could not find any nested properties for [{}].", propMeta.getName());
                return false;
            }
            boolean hasComposableProperty = props.stream().anyMatch(prop -> propertyName.equals(propMeta.getName() + NAME_SEPARATOR + prop));
            LOG.trace("Composable property match for [{}] under parent [{}]: [{}].", propertyName, propMeta.getName(), hasComposableProperty);
            return hasComposableProperty;
        }
    }

    protected DomibusPropertyMetadata getComposablePropertyMetadata(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        DomibusPropertyMetadata composablePropertyMetadata = map.values().stream()
                .filter(Objects::nonNull)
                .filter(propertyMetadata -> propertyMetadata.isComposable())
                .filter(propertyMetadata -> propertyName.startsWith(propertyMetadata.getName() + NAME_SEPARATOR))
                .max(Comparator.comparingInt(propertyMetadata -> propertyMetadata.getName().length()))
                .orElse(null);
        LOG.trace("Composable parent metadata for property [{}]: [{}].", propertyName,
                composablePropertyMetadata == null ? null : composablePropertyMetadata.getName());
        return composablePropertyMetadata;
    }

    protected DomibusPropertyMetadata resolveComposableChildMetadata(String propertyName) {
        DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        if (parentMetadata == null) {
            return null;
        }

        DomibusPropertyMetadata childPrototype = getComposableChildPropertyMetadata(allPropertyMetadataMap, parentMetadata, propertyName);
        if (childPrototype == null) {
            return null;
        }

        DomibusPropertyMetadata resolvedChildMetadata = clonePropertyMetadata(propertyName, childPrototype);
        resolvedChildMetadata.setParent(parentMetadata);
        resolvedChildMetadata.setComposable(false);
        return resolvedChildMetadata;
    }

    /**
     * Resolves the declared child metadata for a concrete composable property, either via a
     * normalized relative child entry or via a placeholder-based prototype template.
     */
    protected DomibusPropertyMetadata getComposableChildPropertyMetadata(Map<String, DomibusPropertyMetadata> map,
                                                                         DomibusPropertyMetadata parentMetadata,
                                                                         String propertyName) {
        DomibusPropertyMetadata.ComposableChildrenPattern parentKind = classifyComposableParent(parentMetadata);
        List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(parentMetadata);

        if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_CHILDREN) {
            return explicitChildPrototypes.stream()
                    .filter(childMetadata -> StringUtils.equals(propertyName, buildStaticChildPropertyName(parentMetadata, childMetadata)))
                    .findFirst()
                    .orElse(null);
        }

        if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN
                || parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE) {
            return findMatchingComposableChildPrototype(map, parentMetadata, propertyName);
        }

        return null;
    }

        protected DomibusPropertyMetadata findMatchingComposableChildPrototype(Map<String, DomibusPropertyMetadata> map,
                                           DomibusPropertyMetadata parentMetadata,
                                           String propertyName) {
        List<String> candidateTemplates = map.entrySet().stream()
            .filter(entry -> entry.getValue() != null)
            .filter(entry -> StringUtils.startsWith(entry.getKey(), parentMetadata.getName() + NAME_SEPARATOR))
            .filter(entry -> composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(entry.getKey()))
            .map(Map.Entry::getKey)
            .toList();

        return composablePropertyMetadataResolver.findMatchingTemplate(candidateTemplates, propertyName)
            .map(map::get)
            .orElse(null);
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
        // We add domibus-core and specific server properties first to avoid infinite loop of bean creation (due to DB properties)
        loadInternalPropertiesIfNeeded();
        if (hasProperty(allPropertyMetadataMap, propertyName)) {
            LOG.trace("Found property metadata [{}] in core properties. Returning.", propertyName);
            return;
        }

        loadExternalPropertiesIfNeeded();
    }

    protected void loadInternalPropertiesIfNeeded() {
        if (internalPropertiesLoaded) {
            return;
        }

        synchronized (propertyMetadataMapLock) {
            if (internalPropertiesLoaded) {
                return;
            }

            LOG.trace("Initializing core properties");
            loadInternalProperties();
            LOG.trace("Finished loading property metadata for internal property managers.");
            internalPropertiesLoaded = true;
        }
    }

    /**
     * Loads external properties (i.e. plugin properties and extension properties)
     * the first time one of them is needed
     */
    protected void loadExternalPropertiesIfNeeded() {
        if (!externalPropertiesLoaded) {
            synchronized (propertyMetadataMapLock) {
                if (!externalPropertiesLoaded) { // double-check locking
                    LOG.trace("Initializing external properties");

                    loadExternalProperties();

                    externalPropertiesLoaded = true;
                    LOG.trace("Finished loading property metadata for external property managers.");
                }
            }
        }
    }

    protected void loadInternalProperties() {
        allPropertyMetadataMap = new HashMap<>();
        internalPropertyMetadataMap = new HashMap<>();

        propertyMetadataManagers.forEach(propertyManager -> loadProperties(propertyManager, propertyManager.toString()));
        materializeComposableRuntimeMetadata();
    }

    /**
     * Materializes all runtime child properties for composable parents that declare child prototypes
     * and already have nested values in the backing property bag.
     */
    protected void materializeComposableRuntimeMetadata() {
        List<DomibusPropertyMetadata> composableParents = allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isComposable)
                .collect(Collectors.toList());

        for (DomibusPropertyMetadata parentMetadata : composableParents) {
            materializeComposableParentRuntimeMetadata(parentMetadata);
        }
    }

    protected void materializeComposableParentRuntimeMetadata(DomibusPropertyMetadata parentMetadata) {
        DomibusPropertyMetadata.ComposableChildrenPattern parentKind = classifyComposableParent(parentMetadata);
        if (parentKind == null) {
            LOG.debug("Skipping runtime materialization for [{}] because no supported composable child declarations were found.", parentMetadata.getName());
            return;
        }

        if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_CHILDREN) {
            for (DomibusPropertyMetadata childPrototype : getExplicitComposableChildPrototypes(parentMetadata)) {
                materializeComposableChildProperty(parentMetadata, childPrototype.getName());
            }
            return;
        }

        List<String> nestedProperties = nestedPropertiesManager.getNestedProperties(parentMetadata);
        if (CollectionUtils.isEmpty(nestedProperties)) {
            LOG.debug("Skipping runtime materialization for [{}] because no nested properties were found.", parentMetadata.getName());
            return;
        }

        if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE) {
            for (String nestedProperty : nestedProperties) {
                materializeDirectLeafTemplateProperty(parentMetadata, nestedProperty);
            }
            return;
        }

        if (parentKind == DomibusPropertyMetadata.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN) {
            List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(parentMetadata);
            List<String> expandedNestedProperties = expandTemplateKeyedNestedProperties(nestedProperties, explicitChildPrototypes);
            LOG.debug("Materializing runtime metadata for template-keyed parent [{}] using nested properties [{}] expanded to [{}]",
                    parentMetadata.getName(), nestedProperties, expandedNestedProperties);
            for (String nestedProperty : expandedNestedProperties) {
                materializeComposableChildProperty(parentMetadata, nestedProperty);
            }
            return;
        }

        List<String> expandedNestedProperties = expandNestedPropertiesWithDeclaredChildren(parentMetadata, nestedProperties);
        LOG.debug("Materializing runtime metadata for [{}] using nested properties [{}]", parentMetadata.getName(), expandedNestedProperties);
        for (String nestedProperty : expandedNestedProperties) {
            materializeComposableChildProperty(parentMetadata, nestedProperty);
        }
    }

    protected void materializeTemplateKeyedConcreteChildProperties(DomibusPropertyMetadata parentMetadata, String concreteKey) {
        if (StringUtils.isBlank(concreteKey)) {
            return;
        }

        List<DomibusPropertyMetadata> declaredChildPrototypes = getDeclaredComposableChildPrototypes(parentMetadata);
        for (DomibusPropertyMetadata childPrototype : declaredChildPrototypes) {
            String nestedProperty = buildTemplateKeyedNestedPropertyName(concreteKey, childPrototype.getName());
            if (StringUtils.equals(nestedProperty, concreteKey)) {
                continue;
            }
            materializeComposableChildProperty(parentMetadata, nestedProperty);
        }
    }

    protected void materializeTemplateKeyedFamilyForDynamicKey(DomibusPropertyMetadata parentMetadata, String dynamicKey) {
        if (StringUtils.isBlank(dynamicKey)) {
            return;
        }

        materializeComposableConcreteKeyedProperty(parentMetadata, dynamicKey);
        materializeTemplateKeyedConcreteChildProperties(parentMetadata, dynamicKey);
    }

    /**
     * Creates and stores one concrete child metadata entry from a declared child prototype and a
     * runtime-discovered nested property name.
     */
    protected void materializeComposableChildProperty(DomibusPropertyMetadata parentMetadata, String nestedProperty) {
        if (StringUtils.isBlank(nestedProperty)) {
            LOG.debug("Skipping runtime child materialization for parent [{}] because nested property [{}] is blank.",
                    parentMetadata == null ? null : parentMetadata.getName(), nestedProperty);
            return;
        }

        String propertyName = parentMetadata.getName() + NAME_SEPARATOR + nestedProperty;
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            LOG.debug("Skipping runtime child materialization for property [{}] because it is already present in the metadata map.", propertyName);
            return;
        }

        DomibusPropertyMetadata materializedChildProperty = resolveComposableChildMetadata(propertyName);
        if (materializedChildProperty == null) {
            LOG.debug("Skipping runtime child materialization for property [{}] because no child prototype was found.", propertyName);
            return;
        }

        allPropertyMetadataMap.put(propertyName, materializedChildProperty);
        if (isInternalPropertyMetadata(parentMetadata)) {
            internalPropertyMetadataMap.put(propertyName, materializedChildProperty);
        }
        LOG.debug("Materialized runtime child property [{}] from prototype [{}].",
                propertyName, materializedChildProperty.getQualifiedName());
    }

    protected void materializeDirectLeafTemplateProperty(DomibusPropertyMetadata parentMetadata, String nestedProperty) {
        if (StringUtils.isBlank(nestedProperty)) {
            return;
        }

        String propertyName = parentMetadata.getName() + NAME_SEPARATOR + nestedProperty;
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            return;
        }

        DomibusPropertyMetadata materializedChildProperty = clonePropertyMetadata(propertyName, parentMetadata);
        materializedChildProperty.setParent(parentMetadata);
        materializedChildProperty.setComposable(false);
        allPropertyMetadataMap.put(propertyName, materializedChildProperty);
        if (isInternalPropertyMetadata(parentMetadata)) {
            internalPropertyMetadataMap.put(propertyName, materializedChildProperty);
        }
    }

    protected List<String> expandNestedPropertiesWithDeclaredChildren(DomibusPropertyMetadata parentMetadata, List<String> nestedProperties) {
        if (CollectionUtils.isEmpty(nestedProperties)) {
            LOG.debug("Returning nested properties unchanged for parent [{}] because the input nested property list is empty.",
                    parentMetadata == null ? null : parentMetadata.getName());
            return nestedProperties;
        }

        List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(parentMetadata);
        if (CollectionUtils.isEmpty(explicitChildPrototypes)) {
            LOG.debug("Returning nested properties unchanged for parent [{}] because no declared child prototypes were found.",
                    parentMetadata == null ? null : parentMetadata.getName());
            return nestedProperties;
        }

        if (parentMetadata.getComposableChildrenPattern() == DomibusPropertyMetadata.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN) {
            return expandTemplateKeyedNestedProperties(nestedProperties, explicitChildPrototypes);
        }

        LinkedHashSet<String> expandedNestedProperties = new LinkedHashSet<>(nestedProperties);
        Set<String> existingDynamicKeys = nestedProperties.stream()
                .map(nestedProperty -> extractDynamicKey(parentMetadata, nestedProperty, explicitChildPrototypes))
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        for (String dynamicKey : existingDynamicKeys) {
            for (DomibusPropertyMetadata childPrototype : explicitChildPrototypes) {
                expandedNestedProperties.add(buildDynamicNestedPropertyName(dynamicKey, childPrototype));
            }
        }

        LOG.debug("Expanded nested properties for parent [{}] from [{}] to [{}].",
                parentMetadata.getName(), nestedProperties, expandedNestedProperties);
        return new ArrayList<>(expandedNestedProperties);
    }

    protected List<String> expandTemplateKeyedNestedProperties(List<String> nestedProperties,
                                                               List<DomibusPropertyMetadata> explicitChildPrototypes) {
        LinkedHashSet<String> expandedNestedProperties = new LinkedHashSet<>(nestedProperties);

        Set<String> dynamicKeys = nestedProperties.stream()
                .map(this::getTemplateKeyedDynamicKey)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        for (String dynamicKey : dynamicKeys) {
            for (DomibusPropertyMetadata childPrototype : explicitChildPrototypes) {
                expandedNestedProperties.add(buildTemplateKeyedNestedPropertyName(dynamicKey, childPrototype.getName()));
            }
        }

        return new ArrayList<>(expandedNestedProperties);
    }

    protected LinkedHashSet<String> getConcreteKeys(List<String> nestedProperties, Set<String> declaredChildNames) {
        return nestedProperties.stream()
                .map(nestedProperty -> {
                    String concreteKey = getConcreteKeyPrefix(nestedProperty);
                    return StringUtils.isNotBlank(concreteKey) ? concreteKey : nestedProperty;
                })
                .filter(StringUtils::isNotBlank)
                .filter(concreteKey -> nestedProperties.contains(concreteKey)
                        || hasDeclaredConcreteKeyedChild(concreteKey, nestedProperties, declaredChildNames))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    protected void materializeComposableConcreteKeyedProperty(DomibusPropertyMetadata parentMetadata, String concreteKey) {
        if (StringUtils.isBlank(concreteKey)) {
            return;
        }

        String propertyName = parentMetadata.getName() + NAME_SEPARATOR + concreteKey;
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            return;
        }

        DomibusPropertyMetadata materializedProperty = clonePropertyMetadata(propertyName, parentMetadata);
        materializedProperty.setParent(parentMetadata);
        materializedProperty.setComposable(false);
        allPropertyMetadataMap.put(propertyName, materializedProperty);
        if (isInternalPropertyMetadata(parentMetadata)) {
            internalPropertyMetadataMap.put(propertyName, materializedProperty);
        }
    }

    protected String getConcreteKeyPrefix(String nestedProperty) {
        if (StringUtils.isBlank(nestedProperty)) {
            return null;
        }

        int firstSeparatorIndex = nestedProperty.indexOf(NAME_SEPARATOR);
        if (firstSeparatorIndex < 0) {
            return null;
        }

        return nestedProperty.substring(0, firstSeparatorIndex);
    }

    protected boolean hasDeclaredConcreteKeyedChild(String concreteKey, List<String> nestedProperties, Set<String> declaredChildNames) {
        return nestedProperties.stream()
                .filter(nestedProperty -> StringUtils.startsWith(nestedProperty, concreteKey + NAME_SEPARATOR))
                .map(nestedProperty -> StringUtils.substringAfter(nestedProperty, concreteKey + NAME_SEPARATOR))
                .anyMatch(declaredChildNames::contains);
    }

    protected List<DomibusPropertyMetadata> getDeclaredComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        return allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(propertyMetadata -> isDeclaredComposableChildPrototype(parentMetadata, propertyMetadata))
                .collect(Collectors.toList());
    }

    protected List<DomibusPropertyMetadata> getExplicitComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        return allPropertyMetadataMap.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .filter(entry -> entry.getValue().getParent() != null)
                .filter(entry -> StringUtils.equals(entry.getValue().getParent().getName(), parentMetadata.getName()))
                .filter(entry -> StringUtils.equals(entry.getKey(), entry.getValue().getQualifiedName()))
                .map(Map.Entry::getValue)
                .collect(Collectors.toList());
    }

    protected DomibusPropertyMetadata.ComposableChildrenPattern classifyComposableParent(DomibusPropertyMetadata parentMetadata) {
        List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(parentMetadata);
        if (CollectionUtils.isNotEmpty(explicitChildPrototypes)) {
            return parentMetadata.getComposableChildrenPattern();
        }

        boolean hasDirectLeafTemplate = allPropertyMetadataMap.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .filter(entry -> StringUtils.startsWith(entry.getKey(), parentMetadata.getName() + NAME_SEPARATOR))
                .anyMatch(entry -> composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(entry.getKey()));
        return hasDirectLeafTemplate ? DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE : null;
    }

    protected String buildStaticChildPropertyName(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata childMetadata) {
        return parentMetadata.getName() + NAME_SEPARATOR + childMetadata.getName();
    }

    protected String buildDynamicNestedPropertyName(String dynamicKey, DomibusPropertyMetadata childMetadata) {
        return dynamicKey + NAME_SEPARATOR + childMetadata.getName();
    }

    protected String buildTemplateKeyedNestedPropertyName(String dynamicKey, String childPrototypeName) {
        return childPrototypeName.replaceFirst("\\[[^\\]]+]", dynamicKey);
    }

    protected String getTemplateKeyedDynamicKey(String nestedProperty) {
        if (StringUtils.isBlank(nestedProperty)) {
            return null;
        }

        int firstSeparatorIndex = nestedProperty.indexOf(NAME_SEPARATOR);
        if (firstSeparatorIndex < 0) {
            return nestedProperty;
        }

        return nestedProperty.substring(0, firstSeparatorIndex);
    }

    protected String extractDynamicKey(DomibusPropertyMetadata parentMetadata,
                                       String nestedProperty,
                                       List<DomibusPropertyMetadata> explicitChildPrototypes) {
        if (StringUtils.isBlank(nestedProperty)) {
            return null;
        }

        for (DomibusPropertyMetadata childPrototype : explicitChildPrototypes) {
            String childSuffix = NAME_SEPARATOR + childPrototype.getName();
            if (StringUtils.endsWith(nestedProperty, childSuffix)) {
                return StringUtils.substring(nestedProperty, 0, nestedProperty.length() - childSuffix.length());
            }
        }

        return nestedProperty;
    }

    /**
     * Treats a metadata entry as a declared child prototype when it is either explicitly linked to
     * the parent or declared as a placeholder-based child template below that parent.
     */
    protected boolean isDeclaredComposableChildPrototype(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata propertyMetadata) {
        if (propertyMetadata == null) {
            LOG.debug("Returning false from isDeclaredComposableChildPrototype because property metadata is null for parent [{}].",
                    parentMetadata == null ? null : parentMetadata.getName());
            return false;
        }

        if (propertyMetadata.getParent() != null && StringUtils.equals(propertyMetadata.getParent().getName(), parentMetadata.getName())) {
            LOG.debug("Returning true from isDeclaredComposableChildPrototype because property [{}] is declared as child of parent [{}].",
                    propertyMetadata.getQualifiedName(), parentMetadata.getName());
            return true;
        }

        boolean declaredPrototype = StringUtils.startsWith(propertyMetadata.getQualifiedName(), parentMetadata.getName() + NAME_SEPARATOR)
                && composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(propertyMetadata.getQualifiedName());
        LOG.debug("Returning [{}] from isDeclaredComposableChildPrototype for property [{}] and parent [{}] based on qualified-name dynamic prototype match.",
                declaredPrototype, propertyMetadata.getQualifiedName(), parentMetadata.getName());
        return declaredPrototype;
    }

    protected void loadExternalProperties() {
        extPropertyManagers.forEach(this::loadExternalProperties);
        materializeComposableRuntimeMetadata();
    }

    protected void loadExternalProperties(DomibusPropertyManagerExt propertyManager) {
        LOG.trace("Loading property metadata for [{}] external property manager.", propertyManager);
        for (Map.Entry<String, DomibusPropertyMetadataDTO> entry : propertyManager.getKnownProperties().entrySet()) {
            DomibusPropertyMetadataDTO extProp = entry.getValue();
            DomibusPropertyMetadata domibusProp = domibusPropertyMetadataMapper.propertyMetadataDTOTopropertyMetadata(extProp);
            allPropertyMetadataMap.put(entry.getKey(), domibusProp);
        }
        normalizeComposableChildMetadata(allPropertyMetadataMap);
    }

    protected void loadProperties(DomibusPropertyMetadataManagerSPI propertyManager, String managerName) {
        LOG.trace("Loading property metadata for [{}] property manager.", managerName);
        for (Map.Entry<String, DomibusPropertyMetadata> entry : propertyManager.getKnownProperties().entrySet()) {
            DomibusPropertyMetadata prop = entry.getValue();
            allPropertyMetadataMap.put(entry.getKey(), prop);
            internalPropertyMetadataMap.put(entry.getKey(), prop);
        }
    }

    protected DomibusPropertyMetadata clonePropertyMetadata(String propertyName, DomibusPropertyMetadata propMeta) {
        DomibusPropertyMetadata newPropMeta = new DomibusPropertyMetadata(propertyName, propMeta);
        LOG.trace("Cloned property metadata from [{}] to [{}].", propMeta.getQualifiedName(), propertyName);
        return newPropMeta;
    }

    protected void normalizeComposableChildMetadata(Map<String, DomibusPropertyMetadata> map) {
        for (Map.Entry<String, DomibusPropertyMetadata> entry : new ArrayList<>(map.entrySet())) {
            DomibusPropertyMetadata propertyMetadata = entry.getValue();
            if (propertyMetadata == null || propertyMetadata.getParent() != null) {
                continue;
            }

            DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(map, entry.getKey());
            if (parentMetadata == null) {
                continue;
            }

            String declaredChildName = getDeclaredChildNameForNormalization(parentMetadata, entry.getKey());
            if (declaredChildName == null) {
                continue;
            }

            DomibusPropertyMetadata normalizedChildMetadata = new DomibusPropertyMetadata(declaredChildName, propertyMetadata);
            normalizedChildMetadata.setParent(parentMetadata);
            map.put(entry.getKey(), normalizedChildMetadata);
        }
    }

    protected String getDeclaredChildNameForNormalization(DomibusPropertyMetadata parentMetadata, String propertyName) {
        if (parentMetadata == null || StringUtils.isBlank(propertyName)) {
            return null;
        }

        String propertyPrefix = parentMetadata.getName() + NAME_SEPARATOR;
        if (!StringUtils.startsWith(propertyName, propertyPrefix)) {
            return null;
        }

        String remainingName = StringUtils.substring(propertyName, propertyPrefix.length());
        DomibusPropertyMetadata.ComposableChildrenPattern pattern = parentMetadata.getComposableChildrenPattern();
        if (pattern == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_CHILDREN) {
            return remainingName;
        }
        if (pattern == DomibusPropertyMetadata.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN
                || pattern == DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE) {
            return remainingName;
        }
        return null;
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
