package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.rest.validators.DomibusPropertyValueValidator;
import eu.domibus.core.rest.validators.FieldBlacklistValidator;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTIES_PASSWORD_VIEW_ALLOW;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_LENGTH_MAX;

/**
 * Responsible with getting the domibus properties that can be changed at runtime, getting and setting their values
 *
 * @author Ion Perpegel
 * @since 4.1.1
 */
@Service
public class DomibusPropertyResourceHelperImpl implements DomibusPropertyResourceHelper {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyResourceHelperImpl.class);

    public static final String ACCEPTED_CHARACTERS_IN_PROPERTY_NAMES = NAME_SEPARATOR;

    public static final String PASSWORD_MASK = "";

    DecimalFormat decimalFormat = new DecimalFormat("0.#");

    private final DomibusPropertyProvider domibusPropertyProvider;

    private final AuthUtils authUtils;

    private final DomibusTaskExecutor domainTaskExecutor;

    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;

    private final DomibusPropertyWriteValidator domibusPropertyWriteValidator;

    private final DomibusPropertyValueValidator domibusPropertyValueValidator;

    private final FieldBlacklistValidator propertyNameBlacklistValidator;

    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    private final ComposablePropertyHelper composablePropertyHelper;

    private final PropertyChangeManager propertyChangeManager;

    private final DomainContextProvider domainContextProvider;

    private final PropertyProviderHelper propertyProviderHelper;

    protected Map<SortMapKey, Comparator<DomibusProperty>> sortingComparatorsMap = new HashMap<>();

    public DomibusPropertyResourceHelperImpl(DomibusPropertyProvider domibusPropertyProvider,
                                             AuthUtils authUtils,
                                             DomibusTaskExecutor domainTaskExecutor,
                                             GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                             DomibusPropertyWriteValidator domibusPropertyWriteValidator,
                                             DomibusPropertyValueValidator domibusPropertyValueValidator,
                                             FieldBlacklistValidator propertyNameBlacklistValidator,
                                             ComposablePropertyMetadataResolver composablePropertyMetadataResolver,
                                             ComposablePropertyHelper composablePropertyHelper,
                                             PropertyChangeManager propertyChangeManager,
                                             DomainContextProvider domainContextProvider,
                                             PropertyProviderHelper propertyProviderHelper) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.authUtils = authUtils;
        this.domainTaskExecutor = domainTaskExecutor;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.domibusPropertyWriteValidator = domibusPropertyWriteValidator;
        this.domibusPropertyValueValidator = domibusPropertyValueValidator;
        this.propertyNameBlacklistValidator = propertyNameBlacklistValidator;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
        this.composablePropertyHelper = composablePropertyHelper;
        this.propertyChangeManager = propertyChangeManager;
        this.domainContextProvider = domainContextProvider;
        this.propertyProviderHelper = propertyProviderHelper;
        this.propertyNameBlacklistValidator.init();

        initSortMap();
    }

    @Override
    public List<DomibusProperty> getAllProperties(DomibusPropertiesFilter filter) {
        if (domibusPropertyProvider.isMultiTenantAware() && !filter.isShowDomain() && !authUtils.isSuperAdmin()) {
            throw new DomibusPropertyException("Cannot request global and super properties if not a super user.");
        }
        List<DomibusProperty> properties = new RetrieveProcess()
                .getByDomain(filter)
                .filterByValue(filter.getValue())
                .sort(filter.getOrderBy(), filter.getAsc())
                .getResults();

        handlePasswords(properties);

        return properties;
    }

    private void handlePasswords(List<DomibusProperty> properties) {
        Boolean allowPasswords = domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTIES_PASSWORD_VIEW_ALLOW);
        if (BooleanUtils.isTrue(allowPasswords)) {
            properties.stream()
                    .filter(property -> property.getMetadata().getTypeAsEnum() == DomibusPropertyMetadata.Type.PASSWORD)
                    .forEach(property -> {
                        property.setValue(PASSWORD_MASK);
                        property.setUsedValue(PASSWORD_MASK);
                    });
        } else {
            properties.removeIf(property -> property.getMetadata().getTypeAsEnum() == DomibusPropertyMetadata.Type.PASSWORD);
        }
    }

    @Override
    public void setPropertyValue(String propertyName, boolean isDomain, String propertyValue) throws DomibusPropertyException {
        if (isDomain) {
            setPropertyValueInCurrentDomain(propertyName, propertyValue);
            return;
        }
        if (!authUtils.isSuperAdmin()) {
            throw new DomibusPropertyException("Cannot set global or super properties if not a super user.");
        }
        propertyProviderHelper.executePropertyUpdate(null,
                () -> setPropertyValueInCurrentDomain(propertyName, propertyValue));
    }

    private void setPropertyValueInCurrentDomain(String propertyName, String propertyValue) {
        validatePropertyWrite(propertyName, propertyValue);
        DomibusPropertyMetadata.Type propertyType = domibusPropertyProvider.getPropertyType(propertyName);
        domibusPropertyProvider.setProperty(propertyName, propertyValue);
        LOG.info("Property [{}] updated to [{}]", propertyName,
                propertyType == DomibusPropertyMetadata.Type.PASSWORD ? "******" : propertyValue);
    }

    @Override
    public DomibusProperty getProperty(String propertyName) {
        validateExists(propertyName);

        DomibusPropertyMetadata propertyMetadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        validateGlobal(propertyName, propertyMetadata);

        DomibusProperty domibusProperty = getValueAndCreateProperty(propertyMetadata);
        handlePassword(propertyName, propertyMetadata, domibusProperty);

        return domibusProperty;
    }

    @Override
    public List<DomibusPropertyMetadata> getChildrenPropertyMetadata(String parentPropertyName) {
        return composablePropertyHelper.getChildrenPropertyMetadata(globalPropertyMetadataManager.getAllProperties(), parentPropertyName);
    }

    @Override
    public List<DomibusProperty> createChildProperties(String parentPropertyName, String suffix, Map<String, String> propertyValues, boolean isDomain) {
        if (isDomain) {
            return doCreateChildProperties(parentPropertyName, suffix, propertyValues, domainContextProvider.getCurrentDomainSafely());
        }
        if (!authUtils.isSuperAdmin()) {
            throw new DomibusPropertyException("Cannot set global or super properties if not a super user.");
        }
        return domainTaskExecutor.submitWithSecurityContext(
                () -> doCreateChildProperties(parentPropertyName, suffix, propertyValues, null));
    }

    protected List<DomibusProperty> doCreateChildProperties(String parentPropertyName, String suffix, Map<String, String> propertyValues, Domain domain) {
        DomibusPropertyMetadata parentMetadata = composablePropertyHelper.getValidatedComposableParentMetadata(
                globalPropertyMetadataManager.getAllProperties(), parentPropertyName);
        String normalizedSuffix = StringUtils.trimToNull(suffix);

        List<Map.Entry<String, String>> propertiesToCreate = composablePropertyHelper.buildChildPropertiesToCreate(
                globalPropertyMetadataManager.getAllProperties(), parentMetadata, normalizedSuffix, propertyValues);
        for (Map.Entry<String, String> propertyToCreate : propertiesToCreate) {
            validateChildPropertyToCreate(parentMetadata, propertyToCreate.getKey(), propertyToCreate.getValue());
        }

        // Make all declared siblings available, but persist only the values supplied in the Add request.
        globalPropertyMetadataManager.materializeComposableChildrenForSuffix(parentMetadata.getName(), normalizedSuffix);

        propertyChangeManager.createPropertyValues(domain, propertiesToCreate, true);
        List<DomibusProperty> createdProperties = new ArrayList<>();
        for (Map.Entry<String, String> propertyToCreate : propertiesToCreate) {
            createdProperties.add(getProperty(propertyToCreate.getKey()));
        }

        LOG.debug("Created [{}] nested properties for parent [{}] and suffix [{}].", createdProperties.size(), parentMetadata.getName(), normalizedSuffix);
        return createdProperties;
    }

    @Override
    public void deleteChildProperties(String parentPropertyName, String suffix, boolean isDomain) {
        if (isDomain) {
            doDeleteChildProperties(parentPropertyName, suffix, domainContextProvider.getCurrentDomainSafely());
            return;
        }
        if (!authUtils.isSuperAdmin()) {
            throw new DomibusPropertyException("Cannot delete global or super properties if not a super user.");
        }
        domainTaskExecutor.submitWithSecurityContext(() -> {
            doDeleteChildProperties(parentPropertyName, suffix, null);
            return null;
        });
    }

    protected void doDeleteChildProperties(String parentPropertyName, String suffix, Domain domain) {
        DomibusPropertyMetadata parentMetadata = composablePropertyHelper.getValidatedComposableParentMetadata(
                globalPropertyMetadataManager.getAllProperties(), parentPropertyName);
        String normalizedSuffix = StringUtils.trimToNull(suffix);

        List<String> propertyNamesToDelete = composablePropertyHelper.getChildPropertyNamesToDelete(
                globalPropertyMetadataManager.getAllProperties(), parentMetadata, normalizedSuffix);
        if (CollectionUtils.isEmpty(propertyNamesToDelete)) {
            return;
        }

        propertyChangeManager.deletePropertyValues(domain, propertyNamesToDelete, true);

        globalPropertyMetadataManager.removeComposableChildrenForSuffix(parentMetadata.getName(), normalizedSuffix);
        LOG.debug("Deleted [{}] nested properties for parent [{}] and suffix [{}].", propertyNamesToDelete.size(), parentMetadata.getName(), normalizedSuffix);
    }

    private void handlePassword(String propertyName, DomibusPropertyMetadata propertyMetadata, DomibusProperty domibusProperty) {
        if (propertyMetadata.getTypeAsEnum() != DomibusPropertyMetadata.Type.PASSWORD) {
            return;
        }

        checkAllowPassword(propertyName, propertyMetadata);

        domibusProperty.setValue(PASSWORD_MASK);
        domibusProperty.setUsedValue(PASSWORD_MASK);
    }

    @Override
    public String getPasswordProperty(String propertyName) {
        validateExists(propertyName);

        DomibusPropertyMetadata propertyMetadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (propertyMetadata.getTypeAsEnum() != DomibusPropertyMetadata.Type.PASSWORD) {
            throw new DomibusPropertyException("Property named " + propertyName + " is not a password");
        }

        validateGlobal(propertyName, propertyMetadata);

        checkAllowPassword(propertyName, propertyMetadata);

        return domibusPropertyProvider.getProperty(propertyName);
    }

    private void checkAllowPassword(String propertyName, DomibusPropertyMetadata propMeta) {
        if (propMeta.getTypeAsEnum() != DomibusPropertyMetadata.Type.PASSWORD) {
            return;
        }

        Boolean allowPasswords = domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTIES_PASSWORD_VIEW_ALLOW);
        if (!allowPasswords) {
            throw new DomibusPropertyException("Not allowed to view or change the password property named: " + propertyName);
        }
    }

    private void validateGlobal(String propertyName, DomibusPropertyMetadata propertyMetadata) {
        if (!authUtils.isAPAdmin() && propertyMetadata.isOnlyGlobal()) {
            throw new DomibusPropertyException("Only super admins can view or change global properties: " + propertyName);
        }
    }

    private void validateExists(String propertyName) {
        if (!globalPropertyMetadataManager.hasKnownProperty(propertyName)) {
            throw new DomibusPropertyException("Unknown property: " + propertyName);
        }
    }

    protected List<DomibusProperty> getPropertyValues(List<DomibusPropertyMetadata> properties) {
        Map<String, DomibusProperty> result = new HashMap<>();

        for (DomibusPropertyMetadata propMeta : properties) {
            if (!propMeta.isComposable()) {
                LOG.trace("Getting property value for non-composable property [{}]", propMeta.getName());
                DomibusProperty prop = getValueAndCreateProperty(propMeta);
                addIfMissing(result, prop);
            } else {
                LOG.trace("Getting property value for composable property [{}]", propMeta.getName());
                List<DomibusProperty> props = getNestedProperties(propMeta);
                props.forEach(prop -> addIfMissing(result, prop));
            }
        }

        return new ArrayList<>(result.values());
    }

    protected List<DomibusProperty> getNestedProperties(DomibusPropertyMetadata propMeta) {
        //add parent property
        List<DomibusProperty> result = new ArrayList<>();
        result.add(getProperty(propMeta.getName()));

        //add nested
        List<String> nestedProps = domibusPropertyProvider.getNestedProperties(propMeta.getName());
        List<DomibusProperty> nested = nestedProps.stream()
                .map(nestedProp -> getProperty(propMeta.getName() + NAME_SEPARATOR + nestedProp))
                .collect(Collectors.toList());
        result.addAll(nested);

        return result;
    }

    protected void validatePropertyWrite(String propertyName, String propertyValue) {
        DomibusPropertyMetadata propMeta = domibusPropertyWriteValidator.validatePropertyWrite(propertyName, propertyValue);
        validatePropertyAccessAndName(propertyName, propMeta);
    }

    protected void validateChildPropertyToCreate(DomibusPropertyMetadata parentMetadata, String propertyName, String propertyValue) {
        DomibusPropertyMetadata propMeta = composablePropertyHelper.resolveComposableChildMetadata(
                globalPropertyMetadataManager.getAllProperties(), parentMetadata, propertyName, DomibusPropertyMetadata::new);
        domibusPropertyWriteValidator.validatePropertyWrite(propertyName, propertyValue, propMeta);
        validatePropertyAccessAndName(propertyName, propMeta);
    }

    protected void validatePropertyAccessAndName(String propertyName, DomibusPropertyMetadata propMeta) {
        validateGlobal(propertyName, propMeta);

        checkAllowPassword(propertyName, propMeta);

        validatePropertyName(propMeta, propertyName);
    }

    protected void validatePropertyMetadata(String propertyName, DomibusPropertyMetadata propMeta) {
        if (propMeta == null) {
            throw new DomibusPropertyException("Cannot set property [" + propertyName + "] because it does not exist.");
        }

        if (!propMeta.isWritable()) {
            throw new DomibusPropertyException("Cannot set property [" + propertyName + "] because it is not writable.");
        }

        if (StringUtils.equals(propMeta.getName(), propertyName) && propMeta.isComposable()) {
            throw new DomibusPropertyException("Cannot set composable property [" + propertyName + "] directly. You can only set its nested properties.");
        }
    }

    protected void validatePropertyValue(String propertyValue, DomibusPropertyMetadata propMeta) {
        DomibusProperty prop = createProperty(propMeta, propertyValue, propertyValue);
        prop.setValue(propertyValue);
        domibusPropertyValueValidator.validate(prop);
    }

    protected void validatePropertyName(DomibusPropertyMetadata propMeta, String propertyName) {
        // we can skip the property name validation for all properties except nested ones since the property name cannot be changed (or a new one added)
        if (!propMeta.isComposable()) {
            LOG.trace("Validated property [{}] is not composable, exiting.", propertyName);
            return;
        }
        propertyNameBlacklistValidator.validate(propertyName, ACCEPTED_CHARACTERS_IN_PROPERTY_NAMES);
    }

    protected void validatePropertyLength(String propertyName, String propertyValue) {
        // do not validate against itself
        if (StringUtils.equals(propertyName, DOMIBUS_PROPERTY_LENGTH_MAX)) {
            LOG.trace("Validated property is [{}], exiting.", propertyName);
            return;
        }
        if (propertyValue == null) {
            LOG.debug("Validated property value [{}] is null, exiting.", propertyName);
            return;
        }
        Integer maxLength = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROPERTY_LENGTH_MAX);
        if (maxLength <= 0) {
            LOG.debug("Property max length value is [{}] not positive; skipping property length validation.", maxLength);
            return;
        }

        if (propertyValue.length() > maxLength) {
            throw new DomibusPropertyException("Invalid property value [" + propertyValue + "] for property [" + propertyName + "]. " +
                    "Maximum accepted length is: " + maxLength);
        }
    }

    protected void validateNumericPropertyMinAndMaxValue(String propertyValue, DomibusPropertyMetadata propMeta) {
        if (!propMeta.getTypeAsEnum().isNumeric()) {
            LOG.debug("Validated property value [{}] is not the type of numeric, positive integer and positive decimal, exiting.", propertyValue);
            return;
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.NUMERIC) {
            validateNumericPropertyValueRange(propertyValue, propMeta);
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.POSITIVE_INTEGER) {
            validatePositiveIntegerMaxValue(propertyValue, propMeta);
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.POSITIVE_DECIMAL) {
            validatePositiveDecimalMaxValue(propertyValue, propMeta);
        }
    }

    protected void validateNumericPropertyValueRange(String propertyValue, DomibusPropertyMetadata propMeta) {
        //Numeric type property accepts negative values also. So the numeric value range is from Long.MIN_VALUE to Long.MAX_VALUE.
        BigDecimal propVal = new BigDecimal(propertyValue);

        if ((propVal.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) < 0) || (propVal.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0)) {
            throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is not in the long value range", propertyValue));
        }

    }

    protected void validatePositiveIntegerMaxValue(String propertyValue, DomibusPropertyMetadata propMeta) {
        if (new BigInteger(propertyValue).compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum integer value allowed", propertyValue));
        }
    }

    protected void validatePositiveDecimalMaxValue(String propertyValue, DomibusPropertyMetadata propMeta) {

        String values[] = propertyValue.split("\\.");
        if (values.length > 1) {
            if (new BigInteger(values[0]).compareTo(BigInteger.valueOf(Integer.MAX_VALUE - 1L)) > 0) {
                throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum decimal value allowed", propertyValue));
            }
        } else {
            if (new BigInteger(values[0]).compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
                throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum decimal value allowed", propertyValue));
            }
        }
    }

    protected DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        // check property metadata is declared
        if (globalPropertyMetadataManager.hasKnownProperty(propertyName)) {
            return globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        }
        return null;
    }

    protected void addIfMissing(Map<String, DomibusProperty> result, DomibusProperty prop) {
        String name = prop.getMetadata().getName();
        if (!result.containsKey(name)) {
            LOG.debug("Adding property with name [{}] to the result list", name);
            result.put(name, prop);
        }
    }

    protected DomibusProperty getValueAndCreateProperty(DomibusPropertyMetadata propMeta) {
        String propertyValue = domibusPropertyProvider.getProperty(propMeta.getName());
        String usedValue = getUsedValue(propMeta, propertyValue);
        return createProperty(propMeta, propertyValue, usedValue);
    }

    private String getUsedValue(DomibusPropertyMetadata propMeta, String propertyValue) {
        if (propMeta.isComposable()) {
            LOG.debug("Property [{}] is composable so no primitive type verification", propMeta.getName());
            return propertyValue;
        }

        if (StringUtils.isEmpty(propertyValue)) {
            LOG.debug("Value of property [{}] is empty so no primitive type verification", propMeta.getName());
            return propertyValue;
        }

        String propertyName = propMeta.getName();
        DomibusPropertyMetadata.Type propertyType = propMeta.getTypeAsEnum();
        try {
            if (propertyType.isIntegerNumber()) {
                return String.valueOf(domibusPropertyProvider.getLongProperty(propertyName));
            }
            if (propertyType.isNumeric()) {
                double propValue = domibusPropertyProvider.getDecimalProperty(propertyName);
                return decimalFormat.format(propValue);
            }
            if (propertyType.isBoolean()) {
                return String.valueOf(domibusPropertyProvider.getBooleanProperty(propertyName));
            }
            return propertyValue;
        } catch (Exception ex) {
            LOG.warn("Encountered error while calling strong typed version of getProperty for [{}]; returning empty.", propertyName, ex);
            return StringUtils.EMPTY;
        }
    }

    protected DomibusProperty createProperty(DomibusPropertyMetadata propMeta, String propertyValue, String usedValue) {
        DomibusProperty prop = new DomibusProperty();
        prop.setMetadata(propMeta);
        prop.setValue(propertyValue);
        prop.setUsedValue(usedValue);
        return prop;
    }

    protected List<DomibusPropertyMetadata> filterProperties(Map<String, DomibusPropertyMetadata> propertiesMap, DomibusPropertiesFilter filter) {
        List<DomibusPropertyMetadata> knownProps = propertiesMap.values().stream()
                .filter(prop -> !containsComposableSegmentPlaceholder(prop.getName()))
                .filter(prop -> filter.isWritable() == null || filter.isWritable() == prop.isWritable())
                .filter(prop -> filter.getName() == null || StringUtils.containsIgnoreCase(prop.getName(), filter.getName()))
                .filter(prop -> filter.getType() == null || StringUtils.equals(filter.getType(), prop.getType()))
                .filter(prop -> filter.getModule() == null || StringUtils.equals(filter.getModule(), prop.getModule()))
                .filter(prop -> isPropertyAvailableInCurrentContext(propertiesMap, prop))
                .collect(Collectors.toList());

        if (!domibusPropertyProvider.isMultiTenantAware()) {
            LOG.debug("Returning [{}] filtered properties because multi-tenancy is disabled.", knownProps.size());
            return knownProps;
        }

        if (filter.isShowDomain()) {
            List<DomibusPropertyMetadata> domainProperties = knownProps.stream().filter(p -> p.isDomain()).collect(Collectors.toList());
            LOG.debug("Returning [{}] filtered domain properties.", domainProperties.size());
            return domainProperties;
        }

        List<DomibusPropertyMetadata> globalAndSuperProperties = knownProps.stream().filter(p -> p.isGlobal() || p.isSuper()).collect(Collectors.toList());
        LOG.debug("Returning [{}] filtered global/super properties for super admin.", globalAndSuperProperties.size());
        return globalAndSuperProperties;
    }

    protected boolean containsComposableSegmentPlaceholder(String propertyName) {
        boolean containsPlaceholder = propertyName != null && composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(propertyName);
        LOG.debug("Returning [{}] from containsComposableSegmentPlaceholder for property [{}].", containsPlaceholder, propertyName);
        return containsPlaceholder;
    }

    protected boolean isPropertyAvailableInCurrentContext(Map<String, DomibusPropertyMetadata> propertiesMap, DomibusPropertyMetadata prop) {
        return !prop.isDynamicChild() || composablePropertyHelper.hasComposableProperty(propertiesMap, prop.getName());
    }

    protected void initSortMap() {
        addPropertyComparator("name", domibusProperty -> domibusProperty.getMetadata().getName());
        addPropertyComparator("type", domibusProperty -> domibusProperty.getMetadata().getType());
        addPropertyComparator("module", domibusProperty -> domibusProperty.getMetadata().getModule());
        addPropertyComparator("usageText", domibusProperty -> domibusProperty.getMetadata().getUsageText());
    }

    protected void addPropertyComparator(String propertyName, Function<DomibusProperty, String> comparatorFunction) {
        Comparator<DomibusProperty> comparator = Comparator.comparing(comparatorFunction);
        sortingComparatorsMap.put(new SortMapKey(propertyName, true), comparator);
        Comparator<DomibusProperty> reverseComparator = comparator.reversed();
        sortingComparatorsMap.put(new SortMapKey(propertyName, false), reverseComparator);
    }

    static class SortMapKey {
        private String field;
        private boolean asc;

        SortMapKey(String field, boolean asc) {
            this.field = field;
            this.asc = asc;
        }

        @Override
        public int hashCode() {
            return new HashCodeBuilder(17, 37)
                    .append(field)
                    .append(asc)
                    .toHashCode();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            SortMapKey obj = (SortMapKey) o;
            return new EqualsBuilder()
                    .append(field, obj.field)
                    .append(asc, obj.asc)
                    .isEquals();
        }

    }

    class RetrieveProcess {
        List<DomibusProperty> properties;

        protected RetrieveProcess getByDomain(DomibusPropertiesFilter filter) {
            if (filter.isShowDomain()) {
                properties = getFilteredPropertyValues(filter);
            } else {
                // Global/super child metadata and values must be resolved in the same null-domain context.
                properties = domainTaskExecutor.submitWithSecurityContext(
                        () -> getFilteredPropertyValues(filter));
            }
            return this;
        }

        private List<DomibusProperty> getFilteredPropertyValues(DomibusPropertiesFilter filter) {
            List<DomibusPropertyMetadata> metadata = filterProperties(globalPropertyMetadataManager.getAllProperties(), filter);
            return getPropertyValues(metadata);
        }

        protected RetrieveProcess filterByValue(String value) {
            if (value == null) {
                return this;
            }
            properties = properties.stream()
                    .filter(prop -> StringUtils.equals(value, prop.getValue()))
                    .collect(Collectors.toList());
            return this;
        }

        protected RetrieveProcess sort(String sortAttribute, boolean sortAscending) {
            Comparator<DomibusProperty> comparator = sortingComparatorsMap.get(new SortMapKey(sortAttribute, sortAscending));
            if (comparator == null) {
                return this;
            }
            properties = properties.stream().sorted(comparator).collect(Collectors.toList());
            return this;
        }

        public List<DomibusProperty> getResults() {
            return properties;
        }
    }
}
