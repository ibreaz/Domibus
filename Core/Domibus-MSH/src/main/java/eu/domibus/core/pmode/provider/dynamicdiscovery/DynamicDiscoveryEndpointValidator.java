package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates receiver certificate availability, discovery alias writes and static FINAL_RECIPIENT equivalence.
 * The caller supplies the effective sending profile; validation never changes PMode, stores or lookup data.
 */
@Service
public class DynamicDiscoveryEndpointValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryEndpointValidator.class);

    private final PolicyService policyService;
    private final SecurityProfileService securityProfileService;
    private final DynamicDiscoveryCertificateResolver certificateResolver;
    private final DynamicPartyCertificateAliases dynamicPartyCertificateAliases;

    public DynamicDiscoveryEndpointValidator(PolicyService policyService,
                                             SecurityProfileService securityProfileService,
                                             DynamicDiscoveryCertificateResolver certificateResolver,
                                             DynamicPartyCertificateAliases dynamicPartyCertificateAliases) {
        this.policyService = policyService;
        this.securityProfileService = securityProfileService;
        this.certificateResolver = certificateResolver;
        this.dynamicPartyCertificateAliases = dynamicPartyCertificateAliases;
    }

    public void validateDiscoveryWrites(String partyName, SecurityProfileConfiguration configuration,
                                         boolean existingDynamicParty, String messageId) throws EbMS3Exception {
        final Set<String> protectedAliases = dynamicPartyCertificateAliases.getProtectedAliases(List.of(partyName));
        for (String alias : dynamicPartyCertificateAliases.getAliasesForProfile(partyName, configuration)) {
            if (protectedAliases.contains(alias)) {
                rejectAlias(alias, "reserved by another party or a local key", messageId);
            }
            if (!existingDynamicParty && certificateResolver.getCertificateFromTruststore(alias, messageId) != null) {
                rejectAlias(alias, "already present without an existing dynamic party owning it", messageId);
            }
            LOG.debug("Certificate alias [{}] is available for discovery of party [{}]", alias, partyName);
        }
    }

    private void rejectAlias(String alias, String reason, String messageId) throws EbMS3Exception {
        LOG.error("Rejecting discovery certificate alias [{}]: [{}]", alias, reason);
        throw EbMS3ExceptionBuilder.getInstance().ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("Discovery certificate alias [" + alias + "] is " + reason)
                .refToMessageId(messageId).mshRole(MSHRole.SENDING).build();
    }

    public String findMissingReceiverCertificateAlias(Party receiverParty, SecurityProfileConfiguration configuration,
                                                       String messageId) throws EbMS3Exception {
        if (policyService.isNoSecurityPolicy(configuration)) {
            LOG.debug("No receiver certificates required by the security policy for party [{}]", receiverParty.getName());
            return null;
        }
        final Set<String> requiredAliases = new LinkedHashSet<>();
        if (configuration.isSignatureEnabled()) {
            final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(receiverParty.getName(), configuration, CertificatePurpose.SIGN);
            LOG.debug("Signature is enabled: requiring SIGN certificate alias [{}] for receiver party [{}]", signatureAlias, receiverParty.getName());
            requiredAliases.add(signatureAlias);
        } else {
            LOG.debug("Signature is disabled: no SIGN certificate alias required for receiver party [{}]", receiverParty.getName());
        }
        if (configuration.isEncryptionEnabled()) {
            final String encryptionAlias = securityProfileService.getCertificateAliasForPurpose(receiverParty.getName(), configuration, CertificatePurpose.ENCRYPT);
            LOG.debug("Encryption is enabled: requiring ENCRYPT certificate alias [{}] for receiver party [{}]", encryptionAlias, receiverParty.getName());
            requiredAliases.add(encryptionAlias);
        } else {
            LOG.debug("Encryption is disabled: no ENCRYPT certificate alias required for receiver party [{}]", receiverParty.getName());
        }
        // Legacy SIGN and ENCRYPT share one alias; configured profiles retain separate purposes.
        for (String alias : requiredAliases) {
            if (certificateResolver.getCertificateFromTruststore(alias, messageId) == null) {
                LOG.debug("Required receiver certificate alias [{}] is missing for party [{}]", alias, receiverParty.getName());
                return alias;
            }
            LOG.debug("Required receiver certificate alias [{}] is available for party [{}]", alias, receiverParty.getName());
        }
        LOG.debug("All required certificate aliases are available for receiver party [{}]", receiverParty.getName());
        return null;
    }

    public void validateStaticReceiver(Party staticReceiver, EndpointInfo endpointInfo, PartyEndpointInfo partyEndpointInfo,
                                        SecurityProfileConfiguration configuration, String messageId) throws EbMS3Exception {
        final List<String> differences = new ArrayList<>();
        // Compare the configured URL exactly; do not collapse distinct paths, queries or tenant endpoints.
        if (StringUtils.isBlank(staticReceiver.getEndpoint()) || StringUtils.isBlank(endpointInfo.getAddress())
                || !StringUtils.equals(staticReceiver.getEndpoint(), endpointInfo.getAddress())) {
            LOG.debug("Static receiver [{}] URL [{}] differs from SMP URL [{}] or is missing",
                    staticReceiver.getName(), staticReceiver.getEndpoint(), endpointInfo.getAddress());
            differences.add("URL differs or is missing (static: " + staticReceiver.getEndpoint() + ", SMP: " + endpointInfo.getAddress() + ")");
        } else {
            LOG.debug("Static receiver [{}] URL matches the SMP URL [{}]", staticReceiver.getName(), endpointInfo.getAddress());
        }
        if (policyService.isNoSecurityPolicy(configuration)) {
            LOG.debug("No certificate comparison required by the security policy for static receiver [{}]", staticReceiver.getName());
        } else {
            compareRequiredStaticCertificates(staticReceiver, endpointInfo, partyEndpointInfo, configuration, messageId, differences);
        }
        if (!differences.isEmpty()) {
            final String reason = "SMP result conflicts with static party [" + staticReceiver.getName() + "]: " + String.join("; ", differences);
            LOG.error("Rejecting FINAL_RECIPIENT discovery before configuration changes: [{}]", reason);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message(reason)
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }
        LOG.info("Reusing static receiver [{}]: SMP URL and required certificates are identical; static configuration and certificates are preserved", staticReceiver.getName());
    }

    private void compareRequiredStaticCertificates(Party staticReceiver, EndpointInfo endpointInfo, PartyEndpointInfo partyEndpointInfo,
                                                   SecurityProfileConfiguration configuration, String messageId, List<String> differences) throws EbMS3Exception {
        if (configuration.isSignatureEnabled()) {
            compareStaticCertificate(staticReceiver, configuration, CertificatePurpose.SIGN,
                    partyEndpointInfo.getSignatureX509Certificate(), messageId, differences);
        } else {
            LOG.debug("Signature is disabled: skipping static SIGN certificate comparison for [{}]", staticReceiver.getName());
        }
        if (configuration.isEncryptionEnabled()) {
            // Legacy discovery installs one certificate for both purposes; keep the same selection here.
            final X509Certificate encryptionCertificate = configuration.isLegacyConfiguration()
                    ? partyEndpointInfo.getSignatureX509Certificate() : certificateResolver.getEncryptionCertificate(endpointInfo.getCertificates());
            compareStaticCertificate(staticReceiver, configuration, CertificatePurpose.ENCRYPT,
                    encryptionCertificate, messageId, differences);
        } else {
            LOG.debug("Encryption is disabled: skipping static ENCRYPT certificate comparison for [{}]", staticReceiver.getName());
        }
    }

    private void compareStaticCertificate(Party staticReceiver, SecurityProfileConfiguration configuration, CertificatePurpose purpose,
                                          X509Certificate discoveredCertificate, String messageId, List<String> differences) throws EbMS3Exception {
        final String alias = securityProfileService.getCertificateAliasForPurpose(staticReceiver.getName(), configuration, purpose);
        final X509Certificate staticCertificate = certificateResolver.getCertificateFromTruststore(alias, messageId);
        if (staticCertificate == null || discoveredCertificate == null || !staticCertificate.equals(discoveredCertificate)) {
            LOG.debug("Static receiver [{}] required [{}] certificate at alias [{}] differs from SMP or is missing", staticReceiver.getName(), purpose, alias);
            differences.add(purpose + " certificate differs or is missing (static alias: " + alias + ")");
            return;
        }
        LOG.debug("Static receiver [{}] required [{}] certificate at alias [{}] matches SMP", staticReceiver.getName(), purpose, alias);
    }

}
