package eu.domibus.core.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;

@Service
public class ComposablePropertyHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ComposablePropertyHelper.class);

    private final NestedPropertiesManager nestedPropertiesManager;
    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    public ComposablePropertyHelper(NestedPropertiesManager nestedPropertiesManager,
                                    ComposablePropertyMetadataResolver composablePropertyMetadataResolver) {
        this.nestedPropertiesManager = nestedPropertiesManager;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
    }

    public boolean hasComposableProperty(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        DomibusPropertyMetadata propMeta = getComposablePropertyMetadata(map, propertyName);
        if (propMeta == null) {
            LOG.trace("Could not find composable property metadata for [{}].", propertyName);
            return false;
        }

        if (composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(propertyName)) {
            LOG.trace("Returning false from hasComposableProperty because property [{}] contains a composable segment placeholder.", propertyName);
            return false;
        }

        List<String> props = nestedPropertiesManager.getNestedProperties(propMeta);
        if (CollectionUtils.isEmpty(props)) {
            LOG.trace("Could not find any nested properties for composable parent [{}] while checking property [{}].",
                    propMeta.getName(), propertyName);
            return false;
        }

        String relativeChildName = StringUtils.substringAfter(propertyName, propMeta.getName() + NAME_SEPARATOR);
        ComposableChildrenPattern pattern = propMeta.getComposableChildrenPattern();
        if (!matchesNestedProperty(pattern, props, relativeChildName)) {
            LOG.trace("Property [{}] does not match any nested property of composable parent [{}] for pattern [{}].",
                    propertyName, propMeta.getName(), pattern);
            return false;
        }

        if (pattern != null && pattern.materializesConcreteKeyNode()) {
            boolean hasDeclaredPrototype = getComposableChildPropertyMetadata(map, propMeta, propertyName) != null;
            LOG.trace("Template prototype match for property [{}] under composable parent [{}]: [{}].",
                    propertyName, propMeta.getName(), hasDeclaredPrototype);
            return hasDeclaredPrototype;
        }

        LOG.trace("Property [{}] matched nested properties of composable parent [{}] with pattern [{}].",
                propertyName, propMeta.getName(), pattern);
        return true;
    }

    public boolean hasComposableSuffix(DomibusPropertyMetadata parentMetadata, String suffix) {
        if (parentMetadata == null || StringUtils.isBlank(suffix)) {
            LOG.debug("Returning false from hasComposableSuffix because parent metadata is [{}] or suffix [{}] is blank.",
                    parentMetadata == null ? null : parentMetadata.getName(), suffix);
            return false;
        }
        List<String> nestedProperties = nestedPropertiesManager.getNestedProperties(parentMetadata);
        boolean found = matchesNestedProperty(parentMetadata.getComposableChildrenPattern(), nestedProperties, suffix);
        LOG.debug("Suffix [{}] presence in current context for composable parent [{}]: [{}].",
                suffix, parentMetadata.getName(), found);
        return found;
    }

    public boolean hasComposableSuffixInAnyDomain(DomibusPropertyMetadata parentMetadata, String suffix) {
        if (parentMetadata == null || StringUtils.isBlank(suffix)) {
            LOG.debug("Returning false from hasComposableSuffixInAnyDomain because parent metadata is [{}] or suffix [{}] is blank.",
                    parentMetadata == null ? null : parentMetadata.getName(), suffix);
            return false;
        }
        List<String> nestedProperties = nestedPropertiesManager.getAllDomainsNestedProperties(parentMetadata);
        boolean found = matchesNestedProperty(parentMetadata.getComposableChildrenPattern(), nestedProperties, suffix);
        LOG.debug("Suffix [{}] presence across domains for composable parent [{}]: [{}].",
                suffix, parentMetadata.getName(), found);
        return found;
    }

    protected boolean matchesNestedProperty(ComposableChildrenPattern pattern, List<String> nestedProperties, String relativeName) {
        if (CollectionUtils.isEmpty(nestedProperties) || StringUtils.isBlank(relativeName)) {
            return false;
        }
        if (pattern == null) {
            return nestedProperties.contains(relativeName);
        }
        return pattern.hasNestedChildProperty(nestedProperties, relativeName, NAME_SEPARATOR);
    }

    public DomibusPropertyMetadata getComposablePropertyMetadata(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        return map.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isComposable)
                .filter(propertyMetadata -> propertyName.startsWith(propertyMetadata.getName() + NAME_SEPARATOR))
                .findAny()
                .orElse(null);
    }

    public DomibusPropertyMetadata getValidatedComposableParentMetadata(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                        String parentPropertyName) {
        String normalizedParentPropertyName = StringUtils.trimToNull(parentPropertyName);
        if (normalizedParentPropertyName == null) {
            LOG.debug("Cannot resolve composable parent metadata because parent property name is blank.");
            throw new DomibusPropertyException("Composable parent property name cannot be blank");
        }

        DomibusPropertyMetadata parentMetadata = allPropertyMetadataMap.get(normalizedParentPropertyName);
        if (parentMetadata == null) {
            LOG.debug("Cannot resolve composable parent metadata because property [{}] is unknown.", normalizedParentPropertyName);
            throw new DomibusPropertyException("Unknown composable parent property: " + normalizedParentPropertyName);
        }
        if (!parentMetadata.isComposable()) {
            LOG.debug("Cannot resolve composable parent metadata because property [{}] is not composable.", normalizedParentPropertyName);
            throw new DomibusPropertyException("Property is not composable: " + normalizedParentPropertyName);
        }

        LOG.debug("Returning composable parent metadata [{}].", parentMetadata.getName());
        return parentMetadata;
    }

    public List<DomibusPropertyMetadata> getChildrenPropertyMetadata(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                     String parentPropertyName) {
        DomibusPropertyMetadata parentMetadata = getValidatedComposableParentMetadata(allPropertyMetadataMap, parentPropertyName);

        List<DomibusPropertyMetadata> childMetadata = getComposableChildInputPrototypes(allPropertyMetadataMap, parentMetadata).stream()
                .sorted(Comparator.comparing(DomibusPropertyMetadata::getName))
                .collect(Collectors.toList());

        if (CollectionUtils.isEmpty(childMetadata)) {
            LOG.debug("No declared child metadata found for composable property [{}].", parentPropertyName);
            throw new DomibusPropertyException("No child property metadata found for composable property: " + parentPropertyName);
        }

        LOG.debug("Returning [{}] declared child metadata entries for composable property [{}].", childMetadata.size(), parentMetadata.getName());
        return childMetadata;
    }

    public List<Map.Entry<String, String>> buildChildPropertiesToCreate(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                        DomibusPropertyMetadata parentMetadata,
                                                                        String suffix,
                                                                        Map<String, String> propertyValues) {
        if (parentMetadata == null) {
            LOG.debug("Cannot create nested properties because parent metadata is null.");
            throw new DomibusPropertyException("Composable parent metadata cannot be null");
        }

        String normalizedSuffix = StringUtils.trimToNull(suffix);
        if (normalizedSuffix == null) {
            LOG.debug("Cannot create nested properties for parent [{}] because suffix is blank.", parentMetadata.getName());
            throw new DomibusPropertyException("Nested property suffix cannot be blank for composable property: " + parentMetadata.getName());
        }
        if (propertyValues == null || propertyValues.isEmpty()) {
            LOG.debug("Cannot create nested properties for parent [{}] and suffix [{}] because no child values were provided.", parentMetadata.getName(), normalizedSuffix);
            throw new DomibusPropertyException("No nested property values were provided for composable property: " + parentMetadata.getName());
        }
        if (hasComposableSuffix(parentMetadata, normalizedSuffix)) {
            LOG.debug("Cannot create nested properties for parent [{}] because suffix [{}] already exists.", parentMetadata.getName(), normalizedSuffix);
            throw new DomibusPropertyException("Cannot create nested properties for composable property: " + parentMetadata.getName() + " because suffix [" + normalizedSuffix + "] already exists");
        }

        Map<String, String> propertiesToCreate = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : propertyValues.entrySet()) {
            String childPropertyName = StringUtils.trimToNull(entry.getKey());
            if (childPropertyName == null) {
                LOG.debug("Cannot create nested properties for parent [{}] because one child property name is blank.", parentMetadata.getName());
                throw new DomibusPropertyException("Nested child property name cannot be blank for composable property: " + parentMetadata.getName());
            }

            DomibusPropertyMetadata childMetadata = resolveComposableChildInputPrototype(allPropertyMetadataMap, parentMetadata, childPropertyName);
            if (childMetadata == null) {
                LOG.debug("Cannot create nested property [{}] for parent [{}] because no declared child metadata exists.", childPropertyName, parentMetadata.getName());
                throw new DomibusPropertyException("Unknown nested child property: " + childPropertyName + " for composable property: " + parentMetadata.getName());
            }

            String concretePropertyName = buildConcreteChildPropertyName(parentMetadata, normalizedSuffix, childMetadata);
            if (concretePropertyName == null) {
                LOG.debug("Cannot create nested property [{}] for parent [{}] and suffix [{}] because the concrete property name could not be derived.",
                        childPropertyName, parentMetadata.getName(), normalizedSuffix);
                throw new DomibusPropertyException("Could not derive nested child property name: " + childPropertyName + " for composable property: " + parentMetadata.getName());
            }

            if (propertiesToCreate.putIfAbsent(concretePropertyName, StringUtils.defaultString(entry.getValue())) != null) {
                throw new DomibusPropertyException("Duplicate child property: " + concretePropertyName);
            }
        }

        LOG.debug("Built [{}] nested properties to create for parent [{}] and suffix [{}].",
                propertiesToCreate.size(), parentMetadata.getName(), normalizedSuffix);
        return new ArrayList<>(propertiesToCreate.entrySet());
    }

    public List<String> getChildPropertyNamesToDelete(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                      DomibusPropertyMetadata parentMetadata,
                                                      String suffix) {
        if (parentMetadata == null) {
            LOG.debug("Cannot delete nested properties because parent metadata is null.");
            throw new DomibusPropertyException("Composable parent metadata cannot be null");
        }

        String normalizedSuffix = StringUtils.trimToNull(suffix);
        if (normalizedSuffix == null) {
            LOG.debug("Cannot delete nested properties for parent [{}] because suffix is blank.", parentMetadata.getName());
            throw new DomibusPropertyException("Nested property suffix cannot be blank for composable property: " + parentMetadata.getName());
        }

        List<String> propertyNamesToDelete = getMaterializedChildPropertyNamesForSuffix(allPropertyMetadataMap, parentMetadata, normalizedSuffix);
        if (CollectionUtils.isEmpty(propertyNamesToDelete)) {
            LOG.debug("No materialized child properties found for parent [{}] and suffix [{}].", parentMetadata.getName(), normalizedSuffix);
        }
        return propertyNamesToDelete;
    }

    public DomibusPropertyMetadata resolveComposableChildMetadata(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                  DomibusPropertyMetadata parentMetadata,
                                                                  String propertyName,
                                                                  BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (parentMetadata == null) {
            LOG.debug("Cannot resolve composable child metadata for property [{}] because parent metadata is null.", propertyName);
            return null;
        }

        ComposableChildrenPattern parentKind = parentMetadata.getComposableChildrenPattern();
        DomibusPropertyMetadata childPrototype = getComposableChildPropertyMetadata(allPropertyMetadataMap, parentMetadata, propertyName);
        if (childPrototype != null) {
            DomibusPropertyMetadata resolvedChildMetadata = clonePropertyMetadata.apply(propertyName, childPrototype);
            LOG.trace("Property metadata [{}] is not preloaded yet; materializing it from declared prototype [{}].",
                    propertyName, childPrototype.getQualifiedName());
            resolvedChildMetadata.setComposable(false);
            resolvedChildMetadata.setDynamicChild(true);
            return resolvedChildMetadata;
        }

        if (parentKind != null && parentKind.fallsBackToParentPrototype()) {
            LOG.debug("Taking DIRECT_LEAF_TEMPLATE branch while resolving child metadata for property [{}] under parent [{}].",
                    propertyName, parentMetadata.getQualifiedName());
            DomibusPropertyMetadata resolvedChildMetadata = clonePropertyMetadata.apply(propertyName, parentMetadata);
            LOG.trace("Property metadata [{}] is not preloaded yet; materializing it from direct-leaf parent prototype [{}].",
                    propertyName, parentMetadata.getQualifiedName());
            resolvedChildMetadata.setParent(parentMetadata);
            resolvedChildMetadata.setComposable(false);
            resolvedChildMetadata.setDynamicChild(true);
            return resolvedChildMetadata;
        }

        LOG.warn("Missing declared composable child metadata for property [{}] under parent [{}].",
                propertyName, parentMetadata.getName());
        return null;
    }

    public DomibusPropertyMetadata getComposableChildPropertyMetadata(Map<String, DomibusPropertyMetadata> map,
                                                                      DomibusPropertyMetadata parentMetadata,
                                                                      String propertyName) {
        ComposableChildrenPattern parentKind = parentMetadata == null ? null : parentMetadata.getComposableChildrenPattern();
        if (parentKind == null) {
            LOG.debug("Cannot resolve child prototype for property [{}] because composable pattern is null for parent [{}].",
                    propertyName, parentMetadata == null ? null : parentMetadata.getName());
            return null;
        }

        if (parentKind.usesTemplatePrototypeLookup()) {
            LOG.trace("Taking TEMPLATE_KEYED_CHILDREN branch while resolving child prototype for property [{}] under parent [{}].",
                    propertyName, parentMetadata.getName());
            DomibusPropertyMetadata resolvedPrototype = findMatchingComposableChildPrototype(map, parentMetadata, propertyName);
            LOG.trace("Resolved template-based child prototype for property [{}] under parent [{}]: [{}].",
                    propertyName, parentMetadata.getName(), resolvedPrototype == null ? null : resolvedPrototype.getQualifiedName());
            return resolvedPrototype;
        }

        LOG.debug("Cannot resolve child prototype for property [{}] under parent [{}] because composable pattern [{}] is unsupported here.",
                propertyName, parentMetadata.getName(), parentKind);
        return null;
    }

    public DomibusPropertyMetadata findMatchingComposableChildPrototype(Map<String, DomibusPropertyMetadata> map,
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

    public void materializeComposableRuntimeMetadata(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                     Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                     Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                     BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        List<DomibusPropertyMetadata> composableParents = allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isComposable)
                .collect(Collectors.toList());

        for (DomibusPropertyMetadata parentMetadata : composableParents) {
            materializeComposableParentRuntimeMetadata(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                    isInternalPropertyMetadata, clonePropertyMetadata);
        }
    }

    public void materializeComposableParentRuntimeMetadata(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                           Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                           DomibusPropertyMetadata parentMetadata,
                                                           Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                           BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (parentMetadata == null) {
            LOG.warn("Skipping runtime materialization because parent metadata is null.");
            return;
        }

        ComposableChildrenPattern parentKind = parentMetadata.getComposableChildrenPattern();
        if (parentKind == null) {
            LOG.warn("Skipping runtime materialization for composable property [{}] because no supported child metadata declarations were found.", parentMetadata.getName());
            return;
        }

        List<String> nestedProperties = nestedPropertiesManager.getAllDomainsNestedProperties(parentMetadata);
        if (CollectionUtils.isEmpty(nestedProperties)) {
            LOG.debug("Skipping runtime materialization for [{}] because no nested properties were found.", parentMetadata.getName());
            return;
        }

        if (parentKind.materializesConcreteKeyNode()) {
            LOG.debug("Taking TEMPLATE_KEYED_CHILDREN branch while materializing runtime metadata for parent [{}].",
                    parentMetadata.getName());
            LinkedHashSet<String> dynamicKeys = nestedProperties.stream()
                    .map(nestedProperty -> parentKind.getDynamicKey(nestedProperty, NAME_SEPARATOR))
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            LOG.debug("Materializing runtime metadata for template-keyed parent [{}] using nested properties [{}] and dynamic keys [{}]",
                    parentMetadata.getName(), nestedProperties, dynamicKeys);
            for (String dynamicKey : dynamicKeys) {
                materializeTemplateKeyedFamilyForDynamicKey(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                        dynamicKey, isInternalPropertyMetadata, clonePropertyMetadata);
            }
            LOG.debug("Finished concrete-key runtime materialization for parent [{}] and keys [{}].", parentMetadata.getName(), dynamicKeys);
            return;
        }

        LOG.debug("Materializing runtime metadata for [{}] using nested properties [{}]", parentMetadata.getName(), nestedProperties);
        for (String nestedProperty : nestedProperties) {
            materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                    nestedProperty, isInternalPropertyMetadata, clonePropertyMetadata);
        }
    }

    public void materializeTemplateKeyedConcreteChildProperties(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                                DomibusPropertyMetadata parentMetadata,
                                                                String concreteKey,
                                                                Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                                BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (StringUtils.isBlank(concreteKey)) {
            LOG.debug("Skipping template-keyed concrete child materialization because concrete key is blank for parent [{}].",
                    parentMetadata == null ? null : parentMetadata.getName());
            return;
        }

        List<DomibusPropertyMetadata> declaredChildPrototypes = getDeclaredComposableChildPrototypes(allPropertyMetadataMap, parentMetadata);
        for (DomibusPropertyMetadata childPrototype : declaredChildPrototypes) {
            String nestedProperty = parentMetadata.getComposableChildrenPattern().buildNestedChildName(concreteKey, childPrototype.getChildName(), NAME_SEPARATOR);
            if (StringUtils.equals(nestedProperty, concreteKey)) {
                LOG.debug("Skipping template-keyed concrete child materialization for parent [{}] and concrete key [{}] because nested property [{}] collapses to the key itself.",
                        parentMetadata == null ? null : parentMetadata.getName(), concreteKey, nestedProperty);
                continue;
            }
            materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                    nestedProperty, isInternalPropertyMetadata, clonePropertyMetadata);
        }
    }

    public void materializeTemplateKeyedFamilyForDynamicKey(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                            Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                            DomibusPropertyMetadata parentMetadata,
                                                            String dynamicKey,
                                                            Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                            BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (StringUtils.isBlank(dynamicKey)) {
            LOG.debug("Skipping template-keyed family materialization because dynamic key is blank for parent [{}].",
                    parentMetadata == null ? null : parentMetadata.getName());
            return;
        }

        materializeComposableConcreteKeyedProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                dynamicKey, isInternalPropertyMetadata, clonePropertyMetadata);
        materializeTemplateKeyedConcreteChildProperties(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                dynamicKey, isInternalPropertyMetadata, clonePropertyMetadata);
    }

    public void materializeComposableChildrenForSuffix(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                       Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                       DomibusPropertyMetadata parentMetadata,
                                                       String suffix,
                                                       Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                       BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (parentMetadata == null) {
            LOG.debug("Skipping explicit child metadata materialization because parent metadata is null.");
            return;
        }
        if (StringUtils.isBlank(suffix)) {
            LOG.debug("Skipping explicit child metadata materialization because suffix is blank for parent [{}].",
                    parentMetadata.getName());
            return;
        }

        ComposableChildrenPattern parentKind = parentMetadata.getComposableChildrenPattern();
        LOG.debug("Materializing explicit child metadata for parent [{}] and suffix [{}] with pattern [{}].",
                parentMetadata.getName(), suffix, parentKind);
        if (parentKind != null && parentKind.materializesConcreteKeyNode()) {
            LOG.debug("Delegating explicit child metadata materialization to template-keyed family materialization for parent [{}] and suffix [{}].",
                    parentMetadata.getName(), suffix);
            materializeTemplateKeyedFamilyForDynamicKey(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                    suffix, isInternalPropertyMetadata, clonePropertyMetadata);
            return;
        }

        LOG.debug("Delegating explicit child metadata materialization to direct child materialization for parent [{}] and suffix [{}].",
                parentMetadata.getName(), suffix);
        materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                suffix, isInternalPropertyMetadata, clonePropertyMetadata);
    }

    public void materializeComposableChildProperty(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                   Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                   DomibusPropertyMetadata parentMetadata,
                                                   String nestedProperty,
                                                   Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                   BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (StringUtils.isBlank(nestedProperty)) {
            LOG.debug("Skipping runtime child materialization for parent [{}] because nested property [{}] is blank.",
                    parentMetadata == null ? null : parentMetadata.getName(), nestedProperty);
            return;
        }

        String propertyName = parentMetadata.getName() + NAME_SEPARATOR + nestedProperty;
        if (allPropertyMetadataMap.containsKey(propertyName)) {
            LOG.trace("Skipping runtime child materialization for property [{}] because it is already present in the metadata map.", propertyName);
            return;
        }

        DomibusPropertyMetadata materializedChildProperty = resolveComposableChildMetadata(allPropertyMetadataMap, parentMetadata,
                propertyName, clonePropertyMetadata);
        if (materializedChildProperty == null) {
            LOG.warn("Skipping runtime child materialization for property [{}] because no declared child metadata was found.", propertyName);
            return;
        }

        allPropertyMetadataMap.put(propertyName, materializedChildProperty);
        if (isInternalPropertyMetadata.test(parentMetadata)) {
            internalPropertyMetadataMap.put(propertyName, materializedChildProperty);
        }
        LOG.trace("Materialized runtime child property [{}] from prototype [{}].",
                propertyName, materializedChildProperty.getQualifiedName());
    }

    private void materializeComposableConcreteKeyedProperty(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                            Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap,
                                                            DomibusPropertyMetadata parentMetadata,
                                                            String concreteKey,
                                                            Predicate<DomibusPropertyMetadata> isInternalPropertyMetadata,
                                                            BiFunction<String, DomibusPropertyMetadata, DomibusPropertyMetadata> clonePropertyMetadata) {
        if (StringUtils.isBlank(concreteKey)) {
            LOG.debug("Skipping concrete keyed materialization because concrete key is blank for parent [{}].",
                    parentMetadata == null ? null : parentMetadata.getName());
            return;
        }

        materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                concreteKey, isInternalPropertyMetadata, clonePropertyMetadata);
        LOG.debug("Finished concrete keyed materialization for parent [{}] and concrete key [{}].",
                parentMetadata == null ? null : parentMetadata.getName(), concreteKey);
    }

    private List<DomibusPropertyMetadata> getDeclaredComposableChildPrototypes(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                               DomibusPropertyMetadata parentMetadata) {
        if (parentMetadata == null) {
            LOG.debug("Returning empty declared composable child prototypes because parent metadata is null.");
            return Collections.emptyList();
        }

        List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(allPropertyMetadataMap, parentMetadata);
        if (!parentMetadata.getComposableChildrenPattern().usesTemplatePrototypeLookup()) {
            return explicitChildPrototypes;
        }

        return explicitChildPrototypes.stream()
                .filter(propertyMetadata -> composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(propertyMetadata.getQualifiedName()))
                .collect(Collectors.toList());
    }

    public List<DomibusPropertyMetadata> getComposableChildInputPrototypes(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                           DomibusPropertyMetadata parentMetadata) {
        return getDeclaredComposableChildPrototypes(allPropertyMetadataMap, parentMetadata);
    }

    public DomibusPropertyMetadata resolveComposableChildInputPrototype(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                        DomibusPropertyMetadata parentMetadata,
                                                                        String childPropertyInput) {
        if (parentMetadata == null || StringUtils.isBlank(childPropertyInput)) {
            LOG.debug("Cannot resolve composable child input prototype for parent [{}] and input [{}].",
                    parentMetadata == null ? null : parentMetadata.getName(), childPropertyInput);
            return null;
        }

        DomibusPropertyMetadata resolvedPrototype = getComposableChildInputPrototypes(allPropertyMetadataMap, parentMetadata).stream()
                .filter(Objects::nonNull)
                .filter(childMetadata -> StringUtils.equals(childPropertyInput, childMetadata.getName())
                        || StringUtils.equals(childPropertyInput, childMetadata.getChildName())
                        || StringUtils.equals(childPropertyInput, getComposableChildInputAlias(parentMetadata, childMetadata)))
                .findFirst()
                .orElse(null);

        if (resolvedPrototype == null) {
            LOG.debug("Returning null composable child input prototype for parent [{}] and input [{}] because no declared prototype matched.",
                    parentMetadata.getName(), childPropertyInput);
        }
        return resolvedPrototype;
    }

    private String getComposableChildInputAlias(DomibusPropertyMetadata parentMetadata,
                                                DomibusPropertyMetadata childMetadata) {
        if (parentMetadata == null || childMetadata == null) {
            LOG.debug("Returning null composable child input alias because parent metadata is [{}] and child metadata is [{}].",
                    parentMetadata == null ? "null" : parentMetadata.getName(),
                    childMetadata == null ? "null" : childMetadata.getQualifiedName());
            return null;
        }

        return parentMetadata.getComposableChildrenPattern().getChildInputAlias(childMetadata.getChildName(), NAME_SEPARATOR);
    }

    private List<DomibusPropertyMetadata> getExplicitComposableChildPrototypes(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                               DomibusPropertyMetadata parentMetadata) {
        return allPropertyMetadataMap.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .filter(entry -> entry.getValue().getParent() != null)
                .filter(entry -> StringUtils.equals(entry.getValue().getParent().getName(), parentMetadata.getName()))
                .filter(entry -> StringUtils.equals(entry.getKey(), entry.getValue().getQualifiedName()))
                .map(Map.Entry::getValue)
                .collect(Collectors.toList());
    }

    public String buildConcreteChildPropertyName(DomibusPropertyMetadata parentMetadata,
                                                 String suffix,
                                                 DomibusPropertyMetadata childPrototype) {
        if (parentMetadata == null || childPrototype == null || StringUtils.isBlank(suffix)) {
            LOG.debug("Cannot build concrete child property name for parent [{}], suffix [{}], child prototype [{}].",
                    parentMetadata == null ? null : parentMetadata.getName(), suffix,
                    childPrototype == null ? null : childPrototype.getQualifiedName());
            return null;
        }

        String nestedPropertyName = parentMetadata.getComposableChildrenPattern().buildNestedChildName(
                suffix, childPrototype.getChildName(), NAME_SEPARATOR);

        return parentMetadata.getName() + NAME_SEPARATOR + nestedPropertyName;
    }

    public List<String> getMaterializedChildPropertyNamesForSuffix(Map<String, DomibusPropertyMetadata> allPropertyMetadataMap,
                                                                   DomibusPropertyMetadata parentMetadata,
                                                                   String suffix) {
        if (parentMetadata == null || StringUtils.isBlank(suffix)) {
            LOG.debug("Cannot get materialized child property names for parent [{}] and suffix [{}].",
                    parentMetadata == null ? null : parentMetadata.getName(), suffix);
            return Collections.emptyList();
        }

        return allPropertyMetadataMap.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isChildProperty)
                .filter(propertyMetadata -> StringUtils.equals(parentMetadata.getName(), propertyMetadata.getParentName()))
                .filter(propertyMetadata -> parentMetadata.getComposableChildrenPattern().matchesMaterializedChildName(
                        propertyMetadata.getChildName(), suffix, NAME_SEPARATOR))
                .map(DomibusPropertyMetadata::getName)
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .collect(Collectors.toList());
    }

    private boolean isDeclaredComposableChildPrototype(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata propertyMetadata) {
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

    public void normalizeComposableChildMetadata(Map<String, DomibusPropertyMetadata> map) {
        for (Map.Entry<String, DomibusPropertyMetadata> entry : new ArrayList<>(map.entrySet())) {
            DomibusPropertyMetadata propertyMetadata = entry.getValue();
            if (propertyMetadata == null || propertyMetadata.getParent() != null) {
                LOG.trace("Skipping composable child metadata normalization for property [{}] because metadata is [{}] and parent is [{}].",
                        entry.getKey(), propertyMetadata == null ? "null" : propertyMetadata.getQualifiedName(),
                        propertyMetadata == null || propertyMetadata.getParent() == null ? null : propertyMetadata.getParent().getName());
                continue;
            }

            DomibusPropertyMetadata parentMetadata = getComposablePropertyMetadata(map, entry.getKey());
            if (parentMetadata == null) {
                LOG.trace("Skipping composable child metadata normalization for property [{}] because no composable parent metadata was found.",
                        entry.getKey());
                continue;
            }

            String declaredChildName = getDeclaredChildNameForNormalization(parentMetadata, entry.getKey());
            if (declaredChildName == null) {
                LOG.trace("Skipping composable child metadata normalization for property [{}] under parent [{}] because declared child name could not be derived.",
                        entry.getKey(), parentMetadata.getName());
                continue;
            }

            DomibusPropertyMetadata normalizedChildMetadata = new DomibusPropertyMetadata(entry.getKey(), propertyMetadata);
            normalizedChildMetadata.setParent(parentMetadata);
            map.put(entry.getKey(), normalizedChildMetadata);
        }
    }

    public String getDeclaredChildNameForNormalization(DomibusPropertyMetadata parentMetadata, String propertyName) {
        if (parentMetadata == null || StringUtils.isBlank(propertyName)) {
            LOG.debug("Cannot derive declared child name for property [{}] because parent metadata is [{}].",
                    propertyName, parentMetadata == null ? "null" : parentMetadata.getName());
            return null;
        }

        String propertyPrefix = parentMetadata.getName() + NAME_SEPARATOR;
        if (!StringUtils.startsWith(propertyName, propertyPrefix)) {
            LOG.debug("Cannot derive declared child name for property [{}] because it does not start with parent prefix [{}].",
                    propertyName, propertyPrefix);
            LOG.trace("Returning [null] while deriving declared child name for property [{}] under parent [{}] because the property does not start with prefix [{}].",
                    propertyName, parentMetadata.getName(), propertyPrefix);
            return null;
        }

        String remainingName = StringUtils.substring(propertyName, propertyPrefix.length());
        ComposableChildrenPattern pattern = parentMetadata.getComposableChildrenPattern();
        if (pattern == ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN
                || pattern == ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE) {
            LOG.trace("Taking [{}] branch while deriving declared child name [{}] for property [{}] under parent [{}].",
                    pattern, remainingName, propertyName, parentMetadata.getName());
        }
        if (pattern == null) {
            LOG.trace("Returning [null] while deriving declared child name for property [{}] under parent [{}] because composable pattern is null.",
                    propertyName, parentMetadata.getName());
            return null;
        }
        LOG.trace("Returning declared child name [{}] for property [{}] under parent [{}] with composable pattern [{}].",
                remainingName, propertyName, parentMetadata.getName(), pattern);
        return remainingName;
    }
}
