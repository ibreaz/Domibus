package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.util.WarningUtil;
import eu.domibus.ext.domain.ErrorDTO;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@Service
public class DomibusPropertyValidatorService {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyValidatorService.class);

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final DomainService domainService;
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;
    private final SmartRetryService smartRetryService;
    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    public DomibusPropertyValidatorService(DomibusPropertyProvider domibusPropertyProvider,
                                           DomainService domainService, DomibusTaskExecutor domibusTaskExecutor,
                                           GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                           SmartRetryService smartRetryService,
                                           ComposablePropertyMetadataResolver composablePropertyMetadataResolver) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainService = domainService;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.smartRetryService = smartRetryService;
        this.composablePropertyMetadataResolver = composablePropertyMetadataResolver;
    }

    public void enforceValidation() {
        LOG.info("Start validating Domibus configuration");

        if (domibusPropertyProvider.isMultiTenantAware()) {
            validationEArchiveAndRetentionForAllDomains();
            validationSmartRetryForAllDomains();

            validateUnsecureLoginAllowed();
        } else {
            validationEArchiveAndRetention();
            validateSmartRetry();
        }
        validatePropertiesPasswordPolicy();
        LOG.info("Finished validating Domibus configuration");
    }

    private void validateSmartRetry() {
        LOG.debug("Validating smart retry properties with Monitoring.");
        List<ErrorDTO> errorDTOS = smartRetryService.validateSmartRetryProperties();
        if(CollectionUtils.isNotEmpty(errorDTOS)) {
            LOG.warn("Invalid configuration for [{}]: smart retry [{}] requires connection monitoring [{}] to be enabled.",
                    StringUtils.join(errorDTOS.stream().map(ErrorDTO::getMessage)),
                            DOMIBUS_SMART_RETRY_ENABLED,
                            DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED);
        }
    }

    private void validationEArchiveAndRetentionForAllDomains() {
        final List<Domain> domains = domainService.getDomains();
        for (Domain domain : domains) {
            domibusTaskExecutor.submit(this::validationEArchiveAndRetention, domain);
        }
    }

    private void validationSmartRetryForAllDomains() {
        final List<Domain> domains = domainService.getDomains();
        for (Domain domain : domains) {
            domibusTaskExecutor.submit(this::validateSmartRetry, domain);
        }
    }

    private void validateUnsecureLoginAllowed() {
        Boolean unsecureLoginAllowed = domibusPropertyProvider.getBooleanProperty(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED);
        if (unsecureLoginAllowed) {
            LOG.warn(WarningUtil.warnOutput(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED + " property is true but it has no effect in multi-tenancy environment!"));
        }
    }

    private void validationEArchiveAndRetention() {
        Boolean eArchive = domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE);
        Boolean deleteOnSuccess = domibusPropertyProvider.getBooleanProperty(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD);

        if (BooleanUtils.isTrue(eArchive) && BooleanUtils.isTrue(deleteOnSuccess)) {
            LOG.warn(WarningUtil.warnOutput("Delete payload on success is active AND Earchive is active -> force disable Delete payload on success "));
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, false);
        }
    }

    public void validatePropertiesPasswordPolicy() {
        LOG.debug("Validating password policy for all the properties of type password.");
        final Pattern passwordPolicyPattern = Pattern.compile(domibusPropertyProvider.getProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN));
        final boolean enforcePropertiesPasswordPolicy = BooleanUtils.isTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE));

        final Map<String, DomibusPropertyMetadata> allProperties = globalPropertyMetadataManager.getAllProperties();
        final List<Map.Entry<String, DomibusPropertyMetadata>> allPasswordProperties = allProperties.entrySet().stream()
                .filter(entry -> Strings.CS.equals(entry.getValue().getType(), DomibusPropertyMetadata.Type.PASSWORD.name()))
                .filter(entry -> !containsComposablePlaceholder(entry.getKey()))
                .toList();

        boolean problemsFound = false;
        for (Map.Entry<String, DomibusPropertyMetadata> propertyEntry : allPasswordProperties) {
            if (!propertyMatchesPasswordPolicy(propertyEntry.getKey(), propertyEntry.getValue(), passwordPolicyPattern)) {
                problemsFound = true;
            }
        }

        if (enforcePropertiesPasswordPolicy && problemsFound) {
            throw new DomibusPropertyException("When [" + DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE + "] is set to true, all password properties must match [" + DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN + "].");
        }
    }

    private boolean propertyMatchesPasswordPolicy(String propertyName, DomibusPropertyMetadata property, Pattern passwordPolicyPattern) {
        boolean result = true;
        // the property can be Global and/or Domain
        if (property.isGlobal() && !globalPropertyMatchesPasswordPolicy(propertyName, passwordPolicyPattern)) {
            result = false;
        }
        // call domainPropertyMatchesPasswordPolicy even if result is false already
        // to display warnings for all the passwords that do not match the password policy
        if (property.isDomain() && !domainPropertyMatchesPasswordPolicy(propertyName, passwordPolicyPattern)) {
            result = false;
        }
        return result;
    }

    private boolean globalPropertyMatchesPasswordPolicy(String propertyName, Pattern passwordPolicyPattern) {
        LOG.debug("Validating password policy for global property [{}].", propertyName);
        final String password = domibusPropertyProvider.getProperty(propertyName);
        if (passwordMatchesPasswordPolicy(password, passwordPolicyPattern)) {
            return true;
        }
        LOG.warn(WarningUtil.warnOutput("Password property [" + propertyName + "] doesn't match the password policy pattern [" + DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN + "]."));
        return false;
    }

    private boolean domainPropertyMatchesPasswordPolicy(String propertyName, Pattern passwordPolicyPattern) {
        LOG.debug("Validating password policy for domain property [{}].", propertyName);
        boolean result = true;
        final List<Domain> domains = domainService.getDomains();
        for (Domain domain : domains) {
            final String password = domibusPropertyProvider.getProperty(domain, propertyName);
            if (!passwordMatchesPasswordPolicy(password, passwordPolicyPattern)) {
                LOG.warn(WarningUtil.warnOutput("Password property [" + propertyName + "] doesn't match the password policy pattern [" + DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN + "] on domain [" + domain.getName() + "]."));
                result = false;
            }
        }
        return result;
    }

    private boolean containsComposablePlaceholder(String propertyName) {
        return propertyName != null && composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(propertyName);
    }

    public boolean passwordMatchesPasswordPolicy(String password, Pattern passwordPolicyPattern) {
        if (StringUtils.isBlank(password)) {
            return true;
        }
        return passwordPolicyPattern.matcher(password).matches();
    }
}
