package eu.domibus.core.crypto;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.api.security.SecurityTokenReferenceEnum;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Cosmin Baciu
 * @since 5.2
 */
@Service
public class SecurityProfileProviderImpl implements SecurityProfileProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityProfileProviderImpl.class);

    protected volatile Map<Domain, DomainSecurityProfileProvider> domainSecurityProfileProviderMap = new HashMap<>();

    @Autowired
    // todo: remove lazy EDELIVERY-15179
    @Lazy
    private DomainSecurityProfileProviderFactory domainSecurityProfileProviderFactory;

    @Autowired
    private DomainContextProvider domainContextProvider;

    public DomainSecurityProfileProvider getDomainSecurityProfileProvider(Domain domain) {
        LOG.debug("Get domain SecurityProfileProviderMap for domain [{}]", domain);
        if (domainSecurityProfileProviderMap.get(domain) == null) {
            synchronized (domainSecurityProfileProviderMap) {
                if (domainSecurityProfileProviderMap.get(domain) == null) { //NOSONAR: double-check locking
                    LOG.debug("Creating domain SecurityProfileProvider for domain [{}]", domain);
                    DomainSecurityProfileProvider domainCertificateProvider = domainSecurityProfileProviderFactory.domainSecurityProfileProvider(domain);
                    domainSecurityProfileProviderMap.put(domain, domainCertificateProvider);
                }
            }
        }
        return domainSecurityProfileProviderMap.get(domain);
    }

    @Override
    public List<SecurityProfileConfiguration> getSecurityProfileConfigurations(Domain domain) {
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfileConfigurations();
    }

    @Override
    public SecurityProfile determineSecurityProfile(SecurityProfileMetadata securityProfileMetadata) {
        Domain domain = domainContextProvider.getCurrentDomain();
        //get all configured security profile configurations
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        final List<SecurityProfileConfiguration> securityProfileConfigurations = securityProfileProvider.getSecurityProfileConfigurations();
        if (CollectionUtils.isEmpty(securityProfileConfigurations)) {
            LOG.warn("No security profile configurations found for domain [{}]", domain);
            return null;
        }
        if (securityProfileConfigurations.size() == 1) {
            LOG.debug("Only one security profile configuration found for domain [{}]", domain);
            final SecurityProfileConfiguration securityProfileConfiguration = securityProfileConfigurations.get(0);
            if (securityProfileConfiguration.isLegacyConfiguration()) {
                LOG.debug("Legacy security profile configuration found for domain [{}]", domain);
                return securityProfileConfiguration.getSecurityProfile();
            }
        }

        final Map<String, String> securityProfileMetadataAsMap = securityProfileMetadataToMap(securityProfileMetadata);

        for (SecurityProfileConfiguration securityProfileConfiguration : securityProfileConfigurations) {
            final Map<String, String> matchExpression = securityProfileConfiguration.getMatchExpression();
            if (securityProfileMatchExpressionMatchesSecurityProfileMetadata(matchExpression, securityProfileMetadataAsMap)) {
                LOG.debug("Security profile [{}] matches metadata [{}]", securityProfileConfiguration.getSecurityProfile().getCode(), securityProfileMetadataAsMap);
                return securityProfileConfiguration.getSecurityProfile();
            }
        }

        LOG.warn("Could not determine security profile for metadata [{}]", securityProfileMetadataAsMap);
        return null;
    }

    protected boolean securityProfileMatchExpressionMatchesSecurityProfileMetadata(Map<String, String> securityProfileMatchExpression, Map<String, String> securityProfileMetadataAsMap) {
        for (Map.Entry<String, String> entry : securityProfileMatchExpression.entrySet()) {
            final String key = entry.getKey();
            final String value = entry.getValue();
            final String metadataValue = securityProfileMetadataAsMap.get(key);
            if (metadataValue == null || !StringUtils.equalsIgnoreCase(metadataValue, value)) {
                LOG.debug("Security profile match expression  [{}] does not match metadata [{}]", securityProfileMatchExpression, securityProfileMetadataAsMap);
                return false;
            }
        }
        return true;

    }

    protected Map<String, String> securityProfileMetadataToMap(SecurityProfileMetadata securityProfileMetadata) {
        Map<String, String> result = new HashMap<>();
        if(securityProfileMetadata == null) {
            LOG.debug("Security profile metadata is null");
            return result;
        }

        result.put("signatureAlgorithm", securityProfileMetadata.getSignatureAlgorithm());
        result.put("encryptionKeyTransportAlgorithm", securityProfileMetadata.getEncryptionKeyTransportAlgorithm());
        result.put("encryptionMGFAlgorithm", securityProfileMetadata.getEncryptionMGFAlgorithm());
        result.put("encryptionKeyAgreementMethod", securityProfileMetadata.getEncryptionKeyAgreementMethod());
        result.put("encryptionKeyDerivationFunction", securityProfileMetadata.getEncryptionKeyDerivationFunction());
        final SecurityTokenReferenceEnum signatureCertificateReferenceType = securityProfileMetadata.getSignatureCertificateReferenceType();
        if(signatureCertificateReferenceType != null) {
            result.put("signatureCertificateReferenceType", signatureCertificateReferenceType.getIdentifierType());
            result.put("isPkiPath", String.valueOf(signatureCertificateReferenceType.isPkiPath()));
        }

        return result;
    }

    /**
     * Resolves the sending configuration for message sending and dynamic-discovery validation.
     * With active profiles, precedence is receiver party, PMode leg, then domain/default configuration.
     * Party overrides are ignored when security profiles are disabled.
     * Missing PMode references or profile configuration raise SecurityProfileException so callers
     * can report a configuration error without catching unrelated NullPointerExceptions.
     */
    public SecurityProfileConfiguration getSecurityProfileConfigurationForSending(LegConfiguration legConfiguration, Party receiverParty) {
        if (receiverParty == null) {
            throw new SecurityProfileException("Receiver party was not found when resolving the sending security profile");
        }
        if (legConfiguration == null) {
            throw new SecurityProfileException("PMode leg was not found when resolving the sending security profile");
        }
        final String configuredSecurityProfile = getSecurityProfileForSending(legConfiguration, receiverParty);
        final SecurityProfileConfiguration securityProfileConfiguration = getSecurityProfileConfigurationWithRSAAsDefault(configuredSecurityProfile);
        if (securityProfileConfiguration == null) {
            throw new SecurityProfileException("Security Profile configuration was not found for security profile: " + configuredSecurityProfile);
        }
        return securityProfileConfiguration;
    }

    /**
     * Shares sending profile resolution with discovery. Returns null when neither is configured, leaving domain/default
     * resolution to getSecurityProfileConfigurationWithRSAAsDefault rather than selecting a second default here.
     */
    private String getSecurityProfileForSending(LegConfiguration legConfiguration, Party receiverParty) {
        final String configuredSecurityProfile = getConfiguredSecurityProfile(legConfiguration, receiverParty);
        if (StringUtils.isBlank(configuredSecurityProfile) && legConfiguration.getSecurity() == null) {
            throw new SecurityProfileException("PMode leg [" + legConfiguration.getName() + "] has no security configuration");
        }
        return configuredSecurityProfile;
    }

    public String getConfiguredSecurityProfile(LegConfiguration legConfiguration, Party party) {
        String configuredProfile = getConfiguredSecurityProfile(
                legConfiguration != null && legConfiguration.getSecurity() != null ? legConfiguration.getSecurity().getSecurityProfile() : null,
                party != null ? party.getSecurityProfile() : null);
        LOG.debug("Resolved configured security profile [{}] for PMode leg [{}] and party [{}]",
                configuredProfile,
                legConfiguration != null ? legConfiguration.getName() : null,
                party != null ? party.getName() : null);
        return configuredProfile;
    }

    @Override
    public String getConfiguredSecurityProfile(String legSecurityProfile, String partySecurityProfile) {
        if (StringUtils.isNotBlank(partySecurityProfile) && !areSecurityProfilesDisabled()) {
            return partySecurityProfile;
        }
        return StringUtils.isNotBlank(legSecurityProfile) ? legSecurityProfile : null;
    }

    @Override
    public SecurityProfileConfiguration getSecurityProfileConfigurationWithRSAAsDefault(String securityProfileCode) throws PModeException {
        Domain domain = domainContextProvider.getCurrentDomain();
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfileCode);
    }

    @Override
    public boolean areSecurityProfilesDisabled() {
        Domain domain = domainContextProvider.getCurrentDomain();
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.areSecurityProfilesDisabled();
    }

    @Override
    public SecurityProfileConfiguration getSecurityProfileConfiguration(String securityProfileCode) {
        Domain domain = domainContextProvider.getCurrentDomain();
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfileConfiguration(securityProfileCode);
    }

    @Override
    public SecurityProfile getSecurityProfileBasedOnTransportProfile(String transportProfile) {
        Domain domain = domainContextProvider.getCurrentDomain();
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfileBasedOnTransportProfile(transportProfile);
    }

    @Override
    public SecurityProfile getSecurityProfileWithRSAAsDefault(String securityProfileCode) throws PModeException {
        SecurityProfileConfiguration securityProfileConfiguration = getSecurityProfileConfigurationWithRSAAsDefault(securityProfileCode);
        return securityProfileConfiguration == null ? null : securityProfileConfiguration.getSecurityProfile();
    }

    @Override
    public List<SecurityProfile> getSecurityProfilesPriorityList(Domain domain) {
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfilesPriorityList();
    }

    @Override
    public SecurityProfile getSecurityProfileWithHighestPriority(Domain domain) {
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        final List<SecurityProfile> securityProfilesPriorityList = securityProfileProvider.getSecurityProfilesPriorityList();
        if (CollectionUtils.isEmpty(securityProfilesPriorityList)) {
            return null;
        }
        //the list is already sorted by priority
        return securityProfilesPriorityList.get(0);
    }

    @Override
    public List<SecurityProfile> getDefinedSecurityProfiles() {
        Domain domain = domainContextProvider.getCurrentDomain();
        final DomainSecurityProfileProvider securityProfileProvider = getDomainSecurityProfileProvider(domain);
        return securityProfileProvider.getSecurityProfilesPriorityList();
    }
}
