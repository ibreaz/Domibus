package eu.domibus.core.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;

@Service
public class ComposablePropertyMetadataHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ComposablePropertyMetadataHelper.class);

    private final NestedPropertiesManager nestedPropertiesManager;
    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    public ComposablePropertyMetadataHelper(NestedPropertiesManager nestedPropertiesManager,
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

        List<String> props = nestedPropertiesManager.getNestedProperties(propMeta);
        if (!CollectionUtils.isEmpty(props)
                && props.stream().anyMatch(prop -> propertyName.equals(propMeta.getName() + NAME_SEPARATOR + prop))) {
            return true;
        }

        if (CollectionUtils.isEmpty(props)) {
            LOG.trace("Could not find any nested properties for [{}]; falling back to declared child prototype matching for [{}].",
                    propMeta.getName(), propertyName);
        }
        return getComposableChildPropertyMetadata(map, propMeta, propertyName) != null;
    }

    public DomibusPropertyMetadata getComposablePropertyMetadata(Map<String, DomibusPropertyMetadata> map, String propertyName) {
        return map.values().stream()
                .filter(Objects::nonNull)
                .filter(DomibusPropertyMetadata::isComposable)
                .filter(propertyMetadata -> propertyName.startsWith(propertyMetadata.getName() + NAME_SEPARATOR))
                .findAny()
                .orElse(null);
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

        List<DomibusPropertyMetadata> explicitChildPrototypes = getExplicitComposableChildPrototypes(map, parentMetadata);

        if (parentKind == ComposableChildrenPattern.DIRECT_CHILDREN) {
            LOG.debug("Taking DIRECT_CHILDREN branch while resolving child prototype for property [{}] under parent [{}].",
                    propertyName, parentMetadata.getName());
            DomibusPropertyMetadata resolvedPrototype = explicitChildPrototypes.stream()
                    .filter(childMetadata -> StringUtils.equals(propertyName, buildStaticChildPropertyName(parentMetadata, childMetadata)))
                    .findFirst()
                    .orElse(null);
            LOG.debug("Resolved direct child prototype for property [{}] under parent [{}]: [{}].",
                    propertyName, parentMetadata.getName(), resolvedPrototype == null ? null : resolvedPrototype.getQualifiedName());
            return resolvedPrototype;
        }

        if (parentKind.usesTemplatePrototypeLookup()) {
            LOG.debug("Taking TEMPLATE_KEYED_CHILDREN branch while resolving child prototype for property [{}] under parent [{}].",
                    propertyName, parentMetadata.getName());
            DomibusPropertyMetadata resolvedPrototype = findMatchingComposableChildPrototype(map, parentMetadata, propertyName);
            LOG.debug("Resolved template-based child prototype for property [{}] under parent [{}]: [{}].",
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

        if (parentKind == ComposableChildrenPattern.DIRECT_CHILDREN) {
            LOG.debug("Taking DIRECT_CHILDREN branch while materializing runtime metadata for parent [{}].",
                    parentMetadata.getName());
            for (DomibusPropertyMetadata childPrototype : getExplicitComposableChildPrototypes(allPropertyMetadataMap, parentMetadata)) {
                materializeComposableChildProperty(allPropertyMetadataMap, internalPropertyMetadataMap, parentMetadata,
                        childPrototype.getChildName(), isInternalPropertyMetadata, clonePropertyMetadata);
            }
            LOG.debug("Finished direct-children runtime materialization for parent [{}].", parentMetadata.getName());
            return;
        }

        List<String> nestedProperties = nestedPropertiesManager.getNestedProperties(parentMetadata);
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
            LOG.debug("Skipping runtime child materialization for property [{}] because it is already present in the metadata map.", propertyName);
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
        LOG.debug("Materialized runtime child property [{}] from prototype [{}].",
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

        return getComposableChildInputPrototypes(allPropertyMetadataMap, parentMetadata).stream()
                .filter(Objects::nonNull)
                .filter(childMetadata -> StringUtils.equals(childPropertyInput, childMetadata.getName())
                        || StringUtils.equals(childPropertyInput, childMetadata.getChildName())
                        || StringUtils.equals(childPropertyInput, getComposableChildInputAlias(parentMetadata, childMetadata)))
                .findFirst()
                .orElse(null);
    }

    private String getComposableChildInputAlias(DomibusPropertyMetadata parentMetadata,
                                                DomibusPropertyMetadata childMetadata) {
        if (parentMetadata == null || childMetadata == null) {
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

    private String buildStaticChildPropertyName(DomibusPropertyMetadata parentMetadata, DomibusPropertyMetadata childMetadata) {
        return parentMetadata.getName() + NAME_SEPARATOR + childMetadata.getChildName();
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
        LOG.trace("Returning declared child name [{}] for property [{}] under parent [{}] with composable pattern [{}].",
                remainingName, propertyName, parentMetadata.getName(), pattern);
        return pattern == null ? null : remainingName;
    }
}