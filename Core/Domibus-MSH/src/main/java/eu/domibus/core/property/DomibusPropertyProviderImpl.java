package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.property.validators.CommaSeparatedRegexListPropertyValidator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.api.property.DomibusPropertyProvider.SPRING_BEAN_NAME;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.KEYSTORE_PERSISTENCE_TYPE_PKCS11;

/**
 * Reads internal and external Domibus properties, including typed values, nested properties,
 * domain fallback and password decryption. Property writes belong to {@link DomibusPropertyManagerImpl}.
 * The primary bean is this read-only implementation, so infrastructure that reads configuration
 * does not depend on the manager's task execution or password encryption services.
 *
 * @author Cosmin Baciu
 * @author Ion Perpegel
 * @since 4.0
 */
// Preserve the bean name used by callers that resolve the provider explicitly.
@Service(SPRING_BEAN_NAME)
// The manager also implements DomibusPropertyProvider; default read injections to this bean.
@Primary
public class DomibusPropertyProviderImpl implements DomibusPropertyProvider {

    public static final int DOMAIN_TITLE_MAX_LENGTH = 50;

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyProviderImpl.class);

    protected final GlobalPropertyMetadataManager globalPropertyMetadataManager;

    private final PropertyProviderDispatcher propertyProviderDispatcher;

    private final PrimitivePropertyTypesManager primitivePropertyTypesManager;

    private final NestedPropertiesManager nestedPropertiesManager;

    protected final ConfigurableEnvironment environment;

    protected final PropertyProviderHelper propertyProviderHelper;

    private final PasswordDecryptionService passwordDecryptionService;

    public DomibusPropertyProviderImpl(GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                       PropertyProviderDispatcher propertyProviderDispatcher,
                                       PrimitivePropertyTypesManager primitivePropertyTypesManager,
                                       NestedPropertiesManager nestedPropertiesManager,
                                       ConfigurableEnvironment environment,
                                       PropertyProviderHelper propertyProviderHelper,
                                       PasswordDecryptionService passwordDecryptionService) {
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.propertyProviderDispatcher = propertyProviderDispatcher;
        this.primitivePropertyTypesManager = primitivePropertyTypesManager;
        this.nestedPropertiesManager = nestedPropertiesManager;
        this.environment = environment;
        this.propertyProviderHelper = propertyProviderHelper;
        this.passwordDecryptionService = passwordDecryptionService;
    }

    @Override
    public String getProperty(String propertyName) throws DomibusPropertyException {
        Domain currentDomain = propertyProviderHelper.getCurrentDomain();
        return getPropertyValue(propertyName, currentDomain);
    }

    @Override
    public String getProperty(Domain domain, String propertyName) throws DomibusPropertyException {
        if (domain == null) {
            throw new DomibusPropertyException("Cannot call method with null domain");
        }

        return getPropertyValue(propertyName, domain);
    }

    @Override
    public Integer getIntegerProperty(String propertyName) {
        checkIntegerProperty(propertyName);
        String value = getProperty(propertyName);
        return primitivePropertyTypesManager.getIntegerValue(propertyName, value);
    }

    @Override
    public Long getLongProperty(String propertyName) {
        checkLongProperty(propertyName);
        String value = getProperty(propertyName);
        return primitivePropertyTypesManager.getLongValue(propertyName, value);
    }

    @Override
    public Double getDecimalProperty(String propertyName) {
        checkDecimalProperty(propertyName);
        String value = getProperty(propertyName);
        return primitivePropertyTypesManager.getDecimalValue(propertyName, value);
    }

    @Override
    public Boolean getBooleanProperty(String propertyName) {
        checkBooleanProperty(propertyName);
        String value = getProperty(propertyName);
        return primitivePropertyTypesManager.getBooleanValue(propertyName, value);
    }

    @Override
    public Boolean getBooleanProperty(Domain domain, String propertyName) {
        checkBooleanProperty(propertyName);
        String domainValue = getProperty(domain, propertyName);
        return primitivePropertyTypesManager.getBooleanValue(propertyName, domainValue);
    }

    @Override
    @Deprecated
    public Set<String> filterPropertiesName(Predicate<String> predicate) {
        return filterPropertyNames(predicate);
    }

    @Override
    public Set<String> filterPropertyNames(Predicate<String> predicate) {
        return propertyProviderHelper.filterPropertyNames(predicate);
    }

    @Override
    public List<String> getNestedProperties(Domain domain, String prefix) {
        DomibusPropertyMetadata propertyMetadata = globalPropertyMetadataManager.getPropertyMetadata(prefix);
        return nestedPropertiesManager.getNestedProperties(domain, propertyMetadata);
    }

    @Override
    public List<String> getNestedProperties(String prefix) {
        return getNestedProperties(null, prefix);
    }

    @Override
    public boolean containsDomainPropertyKey(Domain domain, String propertyName) {
        final String domainPropertyName = propertyProviderHelper.getPropertyKeyForDomain(domain, propertyName);
        boolean domainPropertyKeyFound = environment.containsProperty(domainPropertyName);
        if (!domainPropertyKeyFound) {
            domainPropertyKeyFound = environment.containsProperty(propertyName);
        }
        return domainPropertyKeyFound;
    }

    @Override
    public boolean containsPropertyKey(String propertyName) {
        return environment.containsProperty(propertyName);
    }

    @Override
    public DomibusPropertyMetadata.Type getPropertyType(String propertyName) {
        DomibusPropertyMetadata meta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        return meta.getTypeAsEnum();
    }

    @Override
    public List<String> getCommaSeparatedPropertyValues(String propertyName) {
        DomibusPropertyMetadata.Type propertyType = getPropertyType(propertyName);
        if (propertyType != DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST) {
            LOG.debug("Cannot get the individual parts for property [{}] because its type [{}] is not a comma separated list one", propertyName, propertyType);
            throw new DomibusPropertyException("Cannot get the individual parts for property " + propertyName
                    + " because its type " + propertyType + " is not a comma separated list one");
        }

        String propertyValue = getProperty(propertyName);
        return Arrays.stream(StringUtils.split(StringUtils.trimToEmpty(propertyValue), ','))
                .map(StringUtils::trimToEmpty)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toList());
    }

    @Override
    public Map<String, String> getSemicolonSeparatedPropertyValuesMap(String propertyName) {
        DomibusPropertyMetadata.Type propertyType = getPropertyType(propertyName);
        if (propertyType != DomibusPropertyMetadata.Type.SEMICOLON_SEPARATED_MAP) {
            LOG.debug("Cannot get the individual parts for property [{}] because its type [{}] is not a semicolon separated map one", propertyName, propertyType);
            throw new DomibusPropertyException("Cannot get the individual parts for property " + propertyName
                    + " because its type " + propertyType + " is not a semicolon separated map one");
        }

        String propertyValue = getProperty(propertyName);
        return Arrays.stream(StringUtils.split(StringUtils.trimToEmpty(propertyValue), ';'))
                .map(StringUtils::trimToEmpty)
                .filter(StringUtils::isNotBlank)
                .map(mapping -> StringUtils.split(StringUtils.trimToEmpty(mapping), '='))
                .filter(entryMap -> entryMap.length == 2)
                .collect(Collectors.toUnmodifiableMap(strings ->  StringUtils.trimToEmpty(strings[0]),
                        strings -> StringUtils.trimToEmpty(strings[1]),
                        (value, duplicate) -> duplicate)); // resolve dupes → keep last
    }

    @Override
    public List<String> getRegexCommaSeparatedProperty(String propertyName) {
        DomibusPropertyMetadata.Type propertyType = getPropertyType(propertyName);
        if (propertyType != DomibusPropertyMetadata.Type.COMMA_SEPARATED_REGEXP_LIST) {
            LOG.debug("Cannot get the individual parts for property [{}] because its type [{}] is not a comma separated regexp list", propertyName, propertyType);
            throw new DomibusPropertyException("Cannot get the individual parts for property " + propertyName
                    + " because its type " + propertyType + " is not a comma separated regexp list");
        }
        String propertyValue = getProperty(propertyName);
        CommaSeparatedRegexListPropertyValidator validator = new CommaSeparatedRegexListPropertyValidator();
        if (validator.isValid(propertyValue)) {
            return validator.splitAndTrim(propertyValue);
        }
        throw new DomibusPropertyException(String.format("Could not parse the property [%s] custom value [%s] to a comma separated list of regular expressions", propertyName, propertyValue));
    }

    protected String getPropertyValue(String propertyName, Domain domain) {
        String value = propertyProviderDispatcher.getInternalOrExternalProperty(propertyName, domain);

        return decryptIfApplicable(propertyName, domain, value);
    }

    protected String getRawPropertyValue(String propertyName, Domain domain) {
        return propertyProviderDispatcher.getInternalOrExternalProperty(propertyName, domain);
    }

    private String decryptIfApplicable(String propertyName, Domain domain, String result) {
        DomibusPropertyMetadata meta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (meta.isEncrypted() && passwordDecryptionService.isValueEncrypted(result)) {
            LOG.debug("Decrypting property [{}]", propertyName);
            result = passwordDecryptionService.decryptProperty(domain, propertyName, result);
        }
        return result;
    }

    private void checkIntegerProperty(String propertyName) {
        // check too broad but cannot narrow it now because of ambigous NUMERIC property type; EDELIVERY-12257
        checkNumericProperty("getIntegerProperty", propertyName);
    }

    private void checkLongProperty(String propertyName) {
        // check too broad but cannot narrow it now because of ambigous NUMERIC property type; EDELIVERY-12257
        checkNumericProperty("getLongProperty", propertyName);
    }

    private void checkDecimalProperty(String propertyName) {
        checkNumericProperty("getDecimalProperty", propertyName);
    }

    private void checkNumericProperty(String methodName, String propertyName) {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (!propMeta.getTypeAsEnum().isNumeric()) {
            throw new DomibusPropertyException(String.format("Cannot call [%s] because property [%s] has [%s] type.", methodName, propertyName, propMeta.getType()));
        }
    }

    private void checkBooleanProperty(String propertyName) {
        DomibusPropertyMetadata propMeta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        if (!propMeta.getTypeAsEnum().isBoolean()) {
            throw new DomibusPropertyException(String.format("Cannot call getBooleanProperty because property [%s] has [%s] type.", propertyName, propMeta.getType()));
        }
    }

    @Override
    public boolean isMultiTenantAware() {
        String internalProperty = getProperty(DomainService.GENERAL_SCHEMA_PROPERTY);
        return StringUtils.isNotBlank(internalProperty);
    }

    @Override
    public boolean isSingleTenantAware() {
        return !isMultiTenantAware();
    }

    @Override
    public boolean isHsmDomain() {
        return getBooleanProperty(DOMIBUS_EXTENSION_IAM_PKCS11_ENABLED)
                && KEYSTORE_PERSISTENCE_TYPE_PKCS11.equals(getProperty(DOMIBUS_SECURITY_KEYSTORE_PERSISTENCE_TYPE));
    }
}
