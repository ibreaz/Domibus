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

    @Override
    public Map<String, DomibusPropertyMetadata> getAllProperties() {
        loadExternalPropertiesIfNeeded();
        return allPropertyMetadataMap;
    }

    @Override
    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DomibusLocalCacheService.DOMIBUS_PROPERTY_METADATA_CACHE, key = "#propertyName")
    public DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        loadPropertiesIfNotFound(propertyName);
        materializeComposableRuntimeMetadataFor(propertyName);

        DomibusPropertyMetadata prop = allPropertyMetadataMap.get(propertyName);
        if (prop != null) {
            if (prop.getParent() != null && !StringUtils.equals(prop.getName(), propertyName)) {
                DomibusPropertyMetadata normalizedChildProperty = clonePropertyMetadata(propertyName, prop);
                normalizedChildProperty.setComposable(false);
                return normalizedChildProperty;
            }
            DomibusPropertyMetadata resolvedComposableChildProperty = getResolvedComposableChildProperty(propertyName, prop);
            if (resolvedComposableChildProperty != null) {
                return resolvedComposableChildProperty;
            }
            LOG.trace("Found property [{}], returning its metadata.", propertyName);
            return prop;
        }

        synchronized (propertyMetadataMapLock) {
            LOG.trace("Acquired lock to search new property: [{}]", propertyName);

            // try to see if it is a compose-able property, i.e. propertyName+suffix
            DomibusPropertyMetadata propMeta = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
            if (propMeta != null) {
                LOG.trace("Found compose-able property [{}], returning its metadata.", propertyName);
                DomibusPropertyMetadata childPropMeta = getComposableChildPropertyMetadata(allPropertyMetadataMap, propMeta, propertyName);
                if (childPropMeta != null) {
                    DomibusPropertyMetadata newChildPropMeta = clonePropertyMetadata(propertyName, childPropMeta);
                    if (newChildPropMeta.getParent() == null) {
                        newChildPropMeta.setParent(propMeta);
                    }
                    newChildPropMeta.setComposable(false);
                    return newChildPropMeta;
                }
                DomibusPropertyMetadata newPropMeta = clonePropertyMetadata(propertyName, propMeta);
                newPropMeta.setComposable(false);
                return newPropMeta;
            }

            // if still not found, initialize metadata on-the-fly
            LOG.warn("Cannot find property metadata for property [{}]. Creating on-the-fly metadata for it.", propertyName);
            DomibusPropertyMetadata newProp = DomibusPropertyMetadata.getOnTheFlyProperty(propertyName);
            return clonePropertyMetadata(propertyName, newProp);
        }
    }

    protected DomibusPropertyMetadata getResolvedComposableChildProperty(String propertyName, DomibusPropertyMetadata existingMetadata) {
        if (existingMetadata.getParent() == null && !existingMetadata.isComposable()) {
            LOG.trace("Skipping composable child resolution for property [{}] because existing metadata [{}] is top-level and not composable.",
                    propertyName, existingMetadata.getName());
            return null;
        }

        DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        if (parentMetadata == null) {
            LOG.trace("No composable parent metadata found for property [{}].", propertyName);
            return null;
        }

        DomibusPropertyMetadata childMetadata = getComposableChildPropertyMetadata(allPropertyMetadataMap, parentMetadata, propertyName);
        if (childMetadata == null) {
            LOG.trace("No composable child metadata found for property [{}] under parent [{}].", propertyName, parentMetadata.getName());
            return null;
        }

        if (existingMetadata.getParent() != null
                && StringUtils.equals(existingMetadata.getParent().getName(), parentMetadata.getName())) {
            if (StringUtils.equals(existingMetadata.getName(), propertyName)) {
                LOG.trace("Keeping existing resolved child metadata [{}] for property [{}].", existingMetadata.getName(), propertyName);
                return existingMetadata;
            }
            DomibusPropertyMetadata resolvedChildMeta = clonePropertyMetadata(propertyName, existingMetadata);
            resolvedChildMeta.setComposable(false);
            LOG.trace("Cloned existing child metadata [{}] for property [{}].", existingMetadata.getName(), propertyName);
            return resolvedChildMeta;
        }

        LOG.trace("Replacing cached metadata [{}] with declared child metadata for property [{}].", existingMetadata.getName(), propertyName);
        DomibusPropertyMetadata newChildPropMeta = clonePropertyMetadata(propertyName, childMetadata);
        if (newChildPropMeta.getParent() == null) {
            newChildPropMeta.setParent(parentMetadata);
        }
        newChildPropMeta.setComposable(false);
        LOG.trace("Returning declared child metadata [{}] for property [{}].", childMetadata.getName(), propertyName);
        return newChildPropMeta;
    }

    @Override
    public DomibusPropertyManagerExt getManagerForProperty(String propertyName) throws DomibusPropertyException {
        loadPropertiesIfNotFound(propertyName);
        materializeComposableRuntimeMetadataFor(propertyName);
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
        return hasProperty(getAllProperties(), propertyName)
                || matchesComposableChildPrototype(getAllProperties(), propertyName);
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
        materializeComposableRuntimeMetadataFor(materializationAnchorProperty);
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
                .findAny()
                .orElse(null);
        LOG.trace("Composable parent metadata for property [{}]: [{}].", propertyName,
                composablePropertyMetadata == null ? null : composablePropertyMetadata.getName());
        return composablePropertyMetadata;
    }

    /**
     * Resolves the declared child metadata for a concrete composable property, either via a
     * normalized relative child entry or via a placeholder-based prototype template.
     */
    protected DomibusPropertyMetadata getComposableChildPropertyMetadata(Map<String, DomibusPropertyMetadata> map,
                                                                         DomibusPropertyMetadata parentMetadata,
                                                                         String propertyName) {
        String relativeChildName = getComposableChildRelativeName(parentMetadata, propertyName);
        if (relativeChildName != null) {
            DomibusPropertyMetadata relativeChildMetadata = map.values().stream()
                    .filter(Objects::nonNull)
                    .filter(propertyMetadata -> propertyMetadata.getParent() != null)
                    .filter(propertyMetadata -> StringUtils.equals(propertyMetadata.getParent().getName(), parentMetadata.getName()))
                    .filter(propertyMetadata -> StringUtils.equals(propertyMetadata.getName(), relativeChildName))
                    .findAny()
                    .orElse(null);
            if (relativeChildMetadata != null) {
                LOG.trace("Found declared relative child metadata [{}] for property [{}].", relativeChildMetadata.getName(), propertyName);
                return relativeChildMetadata;
            }
        }

        DomibusPropertyMetadata prototypeMetadata = map.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .filter(entry -> StringUtils.startsWith(entry.getKey(), parentMetadata.getName() + NAME_SEPARATOR))
                .filter(entry -> composablePropertyMetadataResolver.matchesComposableChildPrototype(propertyName, entry.getKey()))
                .map(Map.Entry::getValue)
                .findAny()
                .orElse(null);
        LOG.trace("Prototype child metadata for property [{}] under parent [{}]: [{}].", propertyName, parentMetadata.getName(),
                prototypeMetadata == null ? null : prototypeMetadata.getName());
        return prototypeMetadata;
    }

    /**
     * Extracts the child-relative name from a concrete property.
     * Example: parent {@code wsplugin.push.rules}, property {@code wsplugin.push.rules.all.endpoint}
     * becomes {@code all.endpoint}.
     */
    protected String getComposableChildRelativeName(DomibusPropertyMetadata parentMetadata, String propertyName) {
        String propertyPrefix = parentMetadata.getName() + NAME_SEPARATOR;
        if (!StringUtils.startsWith(propertyName, propertyPrefix)) {
            LOG.trace("Property [{}] does not start with parent prefix [{}].", propertyName, propertyPrefix);
            return null;
        }

        String remainingName = StringUtils.substring(propertyName, propertyPrefix.length());
        int nestedPropertySeparatorIndex = StringUtils.indexOf(remainingName, NAME_SEPARATOR);
        if (nestedPropertySeparatorIndex < 0) {
            LOG.trace("Property [{}] has no nested child segment relative to parent [{}].", propertyName, parentMetadata.getName());
            return null;
        }

        String relativeChildName = StringUtils.substring(remainingName, nestedPropertySeparatorIndex + 1);
        LOG.trace("Relative child name for property [{}] under parent [{}]: [{}].", propertyName, parentMetadata.getName(), relativeChildName);
        return relativeChildName;
    }

    /**
     * Checks whether any declared child prototype template can match the provided concrete property.
     */
    protected boolean matchesComposableChildPrototype(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        boolean matchesComposablePrototype = map.keySet().stream()
                .anyMatch(propertyTemplate -> composablePropertyMetadataResolver.matchesComposableChildPrototype(propertyName, propertyTemplate));
        LOG.trace("Composable child prototype match for property [{}]: [{}].", propertyName, matchesComposablePrototype);
        return matchesComposablePrototype;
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

        boolean matchesComposablePrototype = manager.getKnownProperties().keySet().stream()
                .anyMatch(propertyTemplate -> composablePropertyMetadataResolver.matchesComposableChildPrototype(propertyName, propertyTemplate));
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
        if (internalPropertyMetadataMap == null) {
            synchronized (propertyMetadataMapLock) {
                if (!internalPropertiesLoaded) { // double-check locking
                    LOG.trace("Initializing core properties");

                    loadInternalProperties();

                    LOG.trace("Finished loading property metadata for internal property managers.");
                    internalPropertiesLoaded = true;
                }
            }
        }
        if (hasProperty(allPropertyMetadataMap, propertyName)) {
            LOG.trace("Found property metadata [{}] in core properties. Returning.", propertyName);
            return;
        }

        loadExternalPropertiesIfNeeded();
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
        List<DomibusPropertyMetadata> composableParentsWithDeclaredChildren = allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isComposable)
                .filter(this::hasDeclaredComposableChildPrototypes)
                .collect(Collectors.toList());

        for (DomibusPropertyMetadata parentMetadata : composableParentsWithDeclaredChildren) {
            List<String> nestedProperties = nestedPropertiesManager.getNestedProperties(parentMetadata);
            if (CollectionUtils.isEmpty(nestedProperties)) {
                LOG.debug("Skipping runtime materialization for [{}] because no nested properties were found.", parentMetadata.getName());
                continue;
            }

            List<String> expandedNestedProperties = expandNestedPropertiesWithDeclaredChildren(parentMetadata, nestedProperties);

            LOG.debug("Materializing runtime metadata for [{}] using nested properties [{}]", parentMetadata.getName(), expandedNestedProperties);

            for (String nestedProperty : expandedNestedProperties) {
                materializeComposableChildProperty(parentMetadata, nestedProperty);
            }
        }
    }

    /**
     * Materializes a single concrete runtime property on demand when lookup happens before the full
     * runtime metadata set has been expanded.
     */
    protected void materializeComposableRuntimeMetadataFor(String propertyName) {
        if (StringUtils.isBlank(propertyName) || allPropertyMetadataMap.containsKey(propertyName)) {
            LOG.debug("Skipping on-demand runtime materialization for property [{}] because it is blank or already loaded.", propertyName);
            return;
        }

        DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        if (parentMetadata == null || !parentMetadata.isComposable()) {
            LOG.debug("Skipping on-demand runtime materialization for property [{}] because parent metadata [{}] is missing or not composable.",
                    propertyName, parentMetadata == null ? null : parentMetadata.getName());
            return;
        }

        if (!hasDeclaredComposableChildPrototypes(parentMetadata)) {
            LOG.debug("Skipping on-demand runtime materialization for property [{}] because parent metadata [{}] has no declared child prototypes.",
                    propertyName, parentMetadata.getName());
            return;
        }

        String nestedProperty = StringUtils.substringAfter(propertyName, parentMetadata.getName() + NAME_SEPARATOR);
        List<String> expandedNestedProperties = expandNestedPropertiesWithDeclaredChildren(parentMetadata, Collections.singletonList(nestedProperty));
        for (String propertyToMaterialize : expandedNestedProperties) {
            materializeComposableChildProperty(parentMetadata, propertyToMaterialize);
        }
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

        DomibusPropertyMetadata childPrototype = getComposableChildPropertyMetadata(allPropertyMetadataMap, parentMetadata, propertyName);
        if (childPrototype == null) {
            LOG.debug("Skipping runtime child materialization for property [{}] because no child prototype was found.", propertyName);
            return;
        }

        DomibusPropertyMetadata materializedChildProperty = new DomibusPropertyMetadata(propertyName, childPrototype);
        if (materializedChildProperty.getParent() == null) {
            materializedChildProperty.setParent(parentMetadata);
        }
        materializedChildProperty.setComposable(false);
        allPropertyMetadataMap.put(propertyName, materializedChildProperty);
        if (isInternalPropertyMetadata(parentMetadata)) {
            internalPropertyMetadataMap.put(propertyName, materializedChildProperty);
        }
        LOG.debug("Materialized runtime child property [{}] from prototype [{}].",
                propertyName, childPrototype.getQualifiedName());
    }

    protected List<String> expandNestedPropertiesWithDeclaredChildren(DomibusPropertyMetadata parentMetadata, List<String> nestedProperties) {
        if (CollectionUtils.isEmpty(nestedProperties)) {
            LOG.debug("Returning nested properties unchanged for parent [{}] because the input nested property list is empty.",
                    parentMetadata == null ? null : parentMetadata.getName());
            return nestedProperties;
        }

        List<DomibusPropertyMetadata> declaredChildPrototypes = getDeclaredComposableChildPrototypes(parentMetadata);
        if (CollectionUtils.isEmpty(declaredChildPrototypes)) {
            LOG.debug("Returning nested properties unchanged for parent [{}] because no declared child prototypes were found.",
                    parentMetadata == null ? null : parentMetadata.getName());
            return nestedProperties;
        }

        LinkedHashSet<String> expandedNestedProperties = new LinkedHashSet<>(nestedProperties);
        Set<String> existingSuffixes = nestedProperties.stream()
                .map(this::getComposableSuffix)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        for (String suffix : existingSuffixes) {
            for (DomibusPropertyMetadata childPrototype : declaredChildPrototypes) {
                expandedNestedProperties.add(suffix + NAME_SEPARATOR + childPrototype.getName());
            }
        }

        LOG.debug("Expanded nested properties for parent [{}] from [{}] to [{}].",
                parentMetadata.getName(), nestedProperties, expandedNestedProperties);
        return new ArrayList<>(expandedNestedProperties);
    }

    protected List<DomibusPropertyMetadata> getDeclaredComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        return allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(propertyMetadata -> isDeclaredComposableChildPrototype(parentMetadata, propertyMetadata))
                .collect(Collectors.toList());
    }

    protected String getComposableSuffix(String nestedPropertyName) {
        if (StringUtils.isBlank(nestedPropertyName)) {
            LOG.trace("Returning null composable suffix because nested property name is blank.");
            return null;
        }

        int separatorIndex = nestedPropertyName.indexOf(NAME_SEPARATOR);
        if (separatorIndex < 0) {
            LOG.trace("Returning full nested property name [{}] as composable suffix because no separator was found.", nestedPropertyName);
            return nestedPropertyName;
        }

        String composableSuffix = nestedPropertyName.substring(0, separatorIndex);
        LOG.trace("Returning composable suffix [{}] extracted from nested property name [{}].", composableSuffix, nestedPropertyName);
        return composableSuffix;
    }

    /**
     * Checks whether the metadata map contains at least one declared child prototype for the given
     * composable parent.
     */
    protected boolean hasDeclaredComposableChildPrototypes(DomibusPropertyMetadata parentMetadata) {
        if (parentMetadata == null) {
            LOG.trace("No declared composable child prototypes because parent metadata is null.");
            return false;
        }

        boolean hasDeclaredChildPrototypes = !getDeclaredComposableChildPrototypes(parentMetadata).isEmpty();
        LOG.trace("Declared composable child prototypes for parent [{}]: [{}].", parentMetadata.getName(), hasDeclaredChildPrototypes);
        return hasDeclaredChildPrototypes;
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
        // make a clone and then add it to the map
        DomibusPropertyMetadata newPropMeta = new DomibusPropertyMetadata(propertyName, propMeta);
        // metadata name may be just the prefix, not be the concrete propertyName,
        // so we set the whole property name here to be correctly used down the stream. Not beautiful

        allPropertyMetadataMap.put(propertyName, newPropMeta);
        if (isInternalPropertyMetadata(propMeta)) {
            internalPropertyMetadataMap.put(propertyName, newPropMeta);
        }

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

            String relativeChildName = getComposableChildRelativeName(parentMetadata, entry.getKey());
            if (relativeChildName == null) {
                continue;
            }

            DomibusPropertyMetadata normalizedChildMetadata = new DomibusPropertyMetadata(relativeChildName, propertyMetadata);
            normalizedChildMetadata.setParent(parentMetadata);
            map.put(entry.getKey(), normalizedChildMetadata);
        }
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
