package eu.domibus.core.crypto;


import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.CertificateException;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.api.DomainCryptoService;
import eu.domibus.core.ebms3.ws.algorithm.DomibusAlgorithmSuiteLoader;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.neethi.Policy;
import org.apache.wss4j.policy.model.AlgorithmSuite;
import org.springframework.stereotype.Service;

import java.security.KeyStoreException;
import java.security.cert.X509Certificate;

/**
 * Provides services needed by the Security Profiles feature
 * @author Lucian FURCA
 * @since 5.1
 */
@Service
public class SecurityProfileService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityProfileService.class);

    protected final DomibusAlgorithmSuiteLoader domibusAlgorithmSuiteLoader;

    protected final PolicyService policyService;

    protected final PModeProvider pModeProvider;

    protected final MultiDomainCryptoService multiDomainCertificateProvider;

    protected final DomainContextProvider domainContextProvider;

    protected final DomainCryptoServiceFactory domainCryptoServiceFactory;

    protected final PartyService partyService;

    protected DomainCryptoService domainCryptoService;


    public SecurityProfileService(DomibusAlgorithmSuiteLoader domibusAlgorithmSuiteLoader,
                                  PolicyService policyService,
                                  PModeProvider pModeProvider,
                                  MultiDomainCryptoService multiDomainCertificateProvider,
                                  DomainContextProvider domainContextProvider,
                                  DomainCryptoServiceFactory domainCryptoServiceFactory,
                                  PartyService partyService) {
        this.domibusAlgorithmSuiteLoader = domibusAlgorithmSuiteLoader;
        this.policyService = policyService;
        this.pModeProvider = pModeProvider;
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainContextProvider = domainContextProvider;
        this.domainCryptoServiceFactory = domainCryptoServiceFactory;
        this.partyService = partyService;
    }

    public boolean isSecurityPolicySet(LegConfiguration legConfiguration) {
        Policy policy;
        try {
            policy = policyService.parsePolicy("policies/" + legConfiguration.getSecurity().getPolicy(), legConfiguration.getSecurity().getProfile());
        } catch (final ConfigurationException e) {
            String message = String.format("Error retrieving policy for leg [%s]", legConfiguration.getName());
            throw new ConfigurationException(message);
        }

        return !policyService.isNoSecurityPolicy(policy);
    }

    /**
     * Retrieves the Asymmetric Signature Algorithm corresponding to the security profile, defaulting to RSA_SHA256
     * correspondent if no security profile is defined
     *
     * @param legConfiguration the leg configuration containing the security profile
     * @throws ConfigurationException thrown when the legConfiguration contains an invalid security profile
     * @return the Asymmetric Signature Algorithm
     */
    public String getSecurityAlgorithm(LegConfiguration legConfiguration) throws ConfigurationException {
        if (!isSecurityPolicySet(legConfiguration)) {
            return null;
        }

        SecurityProfile securityProfile = legConfiguration.getSecurity().getProfile();
        if (securityProfile == null) {
            LOG.info("The leg configuration contains no security profile info so the default RSA_SHA256 algorithm is used.");
            securityProfile = SecurityProfile.RSA;
        }
        final AlgorithmSuite.AlgorithmSuiteType algorithmSuiteType = domibusAlgorithmSuiteLoader.getAlgorithmSuiteType(securityProfile);
        return algorithmSuiteType.getAsymmetricSignature();
    }

    public String getAliasForSigning(LegConfiguration legConfiguration, String senderName) {
        return getAliasForSigning(legConfiguration.getSecurity().getProfile(), senderName);
    }

    public String getAliasForSigning(SecurityProfile securityProfile, String senderName) {
        String alias = senderName;
        if (securityProfile != null) {
            alias = senderName + "_" + StringUtils.lowerCase(securityProfile.getProfile()) + "_sign";
        }
        LOG.info("The following alias was determined for signing: [{}]", alias);
        return alias;
    }

    public String getAliasForEncrypting(LegConfiguration legConfiguration, String receiverName) {
        String alias = receiverName;
        SecurityProfile securityProfile = legConfiguration.getSecurity().getProfile();
        if (securityProfile != null) {
            alias = receiverName + "_" + StringUtils.lowerCase(securityProfile.getProfile()) + "_encrypt";

        }
        LOG.info("The following alias was determined for encrypting: [{}]", alias);
        return alias;
    }

    public CertificatePurpose extractCertificatePurpose(String alias) {
        return CertificatePurpose.lookupByName(StringUtils.substringAfterLast(alias, "_").toUpperCase());
    }

    public SecurityProfile extractSecurityProfile(String alias) {
        return SecurityProfile.lookupByName(StringUtils.substringAfterLast(StringUtils.substringBeforeLast(alias,"_"), "_").toUpperCase());
    }

    /**
     * Checks if the signing certificate of the acknowledgement message sender is in the TrustStore
     * @param legConfiguration - the legConfiguration
     * @param partyId - the partyId for which the certificate is retrieved
     */
    public void checkIfAcknowledgmentSigningCertificateIsInTheTrustStore(final LegConfiguration legConfiguration, String partyId) {
        if (domainCryptoService == null) {
            domainCryptoService = domainCryptoServiceFactory.domainCryptoService(domainContextProvider.getCurrentDomain());
        }

        String senderName = partyService.getPartyName(partyId);
        String aliasForSigning = getAliasForSigning(legConfiguration, senderName);

        try {
            X509Certificate cert = domainCryptoService.getCertificateFromTrustStore(aliasForSigning);
            if (cert == null) {
                String exceptionMessage = String.format("Signing certificate for sender [%s] could not be found in the TrustStore", senderName);
                throw new CertificateException(DomibusCoreErrorCode.DOM_005, exceptionMessage);
            }
        } catch (KeyStoreException e) {
            String exceptionMessage = String.format("Failed to get signing certificate for sender [%s] from truststore: %s", senderName, e.getMessage());
            throw new CertificateException(DomibusCoreErrorCode.DOM_005, exceptionMessage);
        }
    }
}
