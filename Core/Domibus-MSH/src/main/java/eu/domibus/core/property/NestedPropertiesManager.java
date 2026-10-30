package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;

/**
 * Responsible with nested properties management
 *
 * @author Ion Perpegel
 * @since 5.0
 */
@Service
public class NestedPropertiesManager {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NestedPropertiesManager.class);

    protected ConfigurableEnvironment environment;

    PropertyProviderHelper propertyProviderHelper;

    public NestedPropertiesManager(ConfigurableEnvironment environment, PropertyProviderHelper propertyProviderHelper) {
        this.environment = environment;
        this.propertyProviderHelper = propertyProviderHelper;
    }

    public List<String> getNestedProperties(DomibusPropertyMetadata propMeta) {
        return getNestedProperties(null, propMeta);
    }

    /**
     * Collects child names across applicable domain, global and super scopes for shared metadata
     * materialization and retention. This inventory must not be used to establish existence or
     * visibility in the current domain.
     */
    public List<String> getAllDomainsNestedProperties(DomibusPropertyMetadata propertyMetadata) {
        Set<String> result = new LinkedHashSet<>();
        boolean multiTenant = propertyProviderHelper.isMultiTenantAware();
        if (!multiTenant || propertyMetadata.isGlobal() || propertyMetadata.isWithFallback()) {
            result.addAll(getFirstLevelProperties(propertyMetadata.getName() + NAME_SEPARATOR));
        }
        if (multiTenant && propertyMetadata.isSuper()) {
            result.addAll(getFirstLevelProperties(propertyProviderHelper.getPropertyKeyForSuper(propertyMetadata.getName()) + NAME_SEPARATOR));
        }
        addAllDomainsPrefixedProperties(propertyMetadata, result);
        return new ArrayList<>(result);
    }

    /**
     * Resolves child names in one scope, including fallback names only when the metadata allows it.
     *
     * @param domain           the explicit domain, or {@code null} to use the current context; an empty context
     *                         selects global/super usage rather than aggregating all domains
     * @param propertyMetadata the composable parent metadata
     * @return names relative to the parent property
     */
    public List<String> getNestedProperties(Domain domain, DomibusPropertyMetadata propertyMetadata) {
        String propertyPrefix = getPropertyPrefix(domain, propertyMetadata);
        LOG.debug("Getting nested properties for prefix [{}]", propertyPrefix);

        Set<String> result = new LinkedHashSet<>(getFirstLevelProperties(propertyPrefix));
        addFallbackProperties(propertyMetadata, result);

        return new ArrayList<>(result);
    }

    protected void addAllDomainsPrefixedProperties(DomibusPropertyMetadata propertyMetadata, Set<String> result) {
        if (!propertyProviderHelper.isMultiTenantAware() || !propertyMetadata.isDomain()) {
            LOG.trace("Skipping domain-prefixed property scan for property [{}] because multi-tenancy is [{}] and domain usage is [{}].",
                    propertyMetadata.getName(), propertyProviderHelper.isMultiTenantAware(), propertyMetadata.isDomain());
            return;
        }
        Set<String> domainPrefixedProperties = getDomainPrefixedFirstLevelProperties(propertyMetadata);
        if (CollectionUtils.isEmpty(domainPrefixedProperties)) {
            LOG.debug("No domain-prefixed nested properties found for property [{}].", propertyMetadata.getName());
            return;
        }
        LOG.debug("Adding domain-prefixed nested properties [{}] for property [{}].",
                domainPrefixedProperties, propertyMetadata.getName());
        result.addAll(domainPrefixedProperties);
    }

    protected void addFallbackProperties(DomibusPropertyMetadata propertyMetadata, Set<String> result) {
        if (!propertyProviderHelper.isMultiTenantAware() || !propertyMetadata.isWithFallback()) {
            LOG.trace("Skipping fallback property scan for property [{}] because multi-tenancy is [{}] and withFallback is [{}].",
                    propertyMetadata.getName(), propertyProviderHelper.isMultiTenantAware(), propertyMetadata.isWithFallback());
            return;
        }
        String fallbackPropertyPrefix = propertyMetadata.getName() + ".";
        Set<String> fallbackPropertiesStartingWithPrefix = getFirstLevelProperties(fallbackPropertyPrefix);
        if (CollectionUtils.isEmpty(fallbackPropertiesStartingWithPrefix)) {
            LOG.debug("No fallback properties found starting with prefix [{}].", fallbackPropertyPrefix);
            return;
        }
        LOG.debug("Adding fallback properties [{}] starting with prefix [{}]", fallbackPropertiesStartingWithPrefix, fallbackPropertyPrefix);
        result.addAll(fallbackPropertiesStartingWithPrefix);
    }

    protected Set<String> getDomainPrefixedFirstLevelProperties(DomibusPropertyMetadata propertyMetadata) {
        String propertyName = propertyMetadata.getName();
        String regex = "[^.]+\\." + Pattern.quote(propertyName) + "\\..+";
        Pattern domainPrefixedPropertyPattern = Pattern.compile(regex);

        Set<String> propertiesStartingWithPrefix = propertyProviderHelper.filterPropertyNames(property -> domainPrefixedPropertyPattern.matcher(property).matches());
        if (CollectionUtils.isEmpty(propertiesStartingWithPrefix)) {
            LOG.debug("No domain-prefixed properties found for property [{}]", propertyName);
            return new LinkedHashSet<>();
        }

        String propertyPrefix = propertyName + NAME_SEPARATOR;
        Set<String> result = propertiesStartingWithPrefix.stream()
                .map(property -> StringUtils.substringAfter(property, propertyPrefix))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LOG.debug("Found domain-prefixed first level properties [{}] for property [{}]", result, propertyName);
        return result;
    }

    private Set<String> getFirstLevelProperties(String propertyPrefix) {
        Set<String> propertiesStartingWithPrefix = propertyProviderHelper.filterPropertyNames(property -> StringUtils.startsWith(property, propertyPrefix));
        if (CollectionUtils.isEmpty(propertiesStartingWithPrefix)) {
            LOG.debug("No properties found starting with prefix [{}]", propertyPrefix);
            return new HashSet<>();
        }

        LOG.debug("Getting the first level properties only from properties [{}] starting with prefix [{}], ", propertiesStartingWithPrefix, propertyPrefix);
        Set<String> result = propertiesStartingWithPrefix.stream()
                .map(property -> StringUtils.substringAfter(property, propertyPrefix))
                .collect(Collectors.toSet());
        if (CollectionUtils.isNotEmpty(result)) {
            LOG.debug("Found first level properties [{}] starting with prefix [{}]", result, propertyPrefix);
        }
        return result;
    }

    protected String getPropertyPrefix(Domain domain, DomibusPropertyMetadata propertyMetadata) {
        String propPrefix = computePropertyPrefix(domain, propertyMetadata);
        if (propPrefix != null) {
            String result = propPrefix + NAME_SEPARATOR;
            LOG.debug("Calculated the property prefix as [{}] for domain [{}] and property [{}].", result, domain, propertyMetadata.getName());
            return result;
        }
        LOG.debug("Calculated the property prefix as null for domain [{}] and property [{}].", domain, propertyMetadata.getName());
        return null;
    }

    /**
     * Composes the property name based on the property usage, domain and name itself
     * <p>
     * Eg. Given domain code = digit and property prefix = jmsplugin.queue.reply.routing it will return digit.jmsplugin.queue.reply.routing
     *
     * @param domain           The domain for which the property
     * @param propertyMetadata
     * @return
     */
    protected String computePropertyPrefix(Domain domain, DomibusPropertyMetadata propertyMetadata) {
        String propertyName = propertyMetadata.getName();
        //prop is only global so the current domain doesn't matter
        if (propertyMetadata.isOnlyGlobal()) {
            LOG.trace("Property [{}] is only global (so the current domain doesn't matter) thus returning the original name.", propertyName);
            return propertyName;
        }

        //single-tenancy mode
        if (!propertyProviderHelper.isMultiTenantAware()) {
            LOG.trace("Single tenancy mode: thus returning the original name for property [{}]", propertyName);
            return propertyName;
        }

        //multi-tenancy mode
        //domain or super property or a combination of 2
        Domain currentDomain = domain != null ? domain : propertyProviderHelper.getCurrentDomain();
        //we have a domain in context so try a domain property
        if (currentDomain != null) {
            if (propertyMetadata.isDomain()) {
                LOG.trace("In multi-tenancy mode, property [{}] has domain usage, thus returning the property key for domain [{}].", propertyName, currentDomain);
                return propertyProviderHelper.getPropertyKeyForDomain(currentDomain, propertyName);
            }
            LOG.debug("Property [{}] is not applicable for a specific domain so null was returned.", propertyName);
            return null;
        }
        //current domain being null, it is super or global property (but not both)
        if (propertyMetadata.isGlobal()) {
            LOG.trace("In multi-tenancy mode, property [{}] has global usage, thus thus returning the original name.", propertyName);
            return propertyName;
        }
        if (propertyMetadata.isSuper()) {
            LOG.trace("In multi-tenancy mode, property [{}] has super usage, thus returning the property key for super.", propertyName);
            return propertyProviderHelper.getPropertyKeyForSuper(propertyName);
        }
        LOG.debug("Property [{}] is not applicable for super users so null was returned.", propertyName);
        return null;
    }

}
