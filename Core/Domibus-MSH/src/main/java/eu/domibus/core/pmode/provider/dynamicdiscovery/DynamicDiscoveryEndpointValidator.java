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
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates receiver certificate availability, discovery alias writes and static FINAL_RECIPIENT equivalence.
 * A static receiver resolved from a FINAL_RECIPIENT result must hold the certificates published in SMP; the
 * published URL is not compared with the static URL, because the destination of such a message is discovered
 * from SMP. The caller supplies the effective sending profile; validation never changes PMode, stores or lookup data.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicDiscoveryEndpointValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryEndpointValidator.class);

    private final PolicyService policyService;
    private final SecurityProfileService securityProfileService;
    private final DynamicDiscoveryCertificateResolver certificateResolver;
    private final DynamicPartyCertificateAliases dynamicPartyCertificateAliases;

    /** Shares existing policy, alias and certificate services so validation uses the sending conventions. */
    public DynamicDiscoveryEndpointValidator(PolicyService policyService,
                                             SecurityProfileService securityProfileService,
                                             DynamicDiscoveryCertificateResolver certificateResolver,
                                             DynamicPartyCertificateAliases dynamicPartyCertificateAliases) {
        this.policyService = policyService;
        this.securityProfileService = securityProfileService;
        this.certificateResolver = certificateResolver;
        this.dynamicPartyCertificateAliases = dynamicPartyCertificateAliases;
    }

    /**
     * Rejects discovery writes to aliases reserved by another party or a local key. For a new dynamic
     * party, also rejects a truststore alias that already exists when no corresponding dynamic party exists.
     * Excludes aliases of the dynamic party being updated from the protected set, unless another
     * party or local key also requires them.
     * Checks legacy/profile-purpose aliases without modifying stores; this is not an atomic reservation.
     */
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

    /** Reports an alias conflict as EBMS:0003 with the triggering message ID for AS4 error correlation. */
    private void rejectAlias(String alias, String reason, String messageId) throws EbMS3Exception {
        LOG.error("Rejecting discovery certificate alias [{}]: [{}]", alias, reason);
        throw EbMS3ExceptionBuilder.getInstance().ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("Discovery certificate alias [" + alias + "] is " + reason)
                .refToMessageId(messageId).mshRole(MSHRole.SENDING).build();
    }

    /**
     * Finds the first absent receiver alias required by the effective sending profile, allowing DDC
     * to restore missing certificates before dispatch. Checks enabled SIGN/ENCRYPT purposes, deduplicates
     * their shared legacy alias, and returns null for no-security or when all required entries exist.
     * Presence is checked here, not certificate validity or equality with newly discovered metadata.
     */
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

    /**
     * Validates a FINAL_RECIPIENT result after its PartyId/type resolves to a static receiver.
     * Compares the certificates required by the effective sending profile; a missing or different
     * certificate produces a correlated EBMS:0010 before the caller changes configuration or lookup data.
     * The URL published in SMP is not compared with the static URL: the destination of a FINAL_RECIPIENT
     * message is discovered from SMP, and sending uses the URL stored with the final recipient's lookup.
     * The static URL can therefore differ, for example when the receiver changed its URL in SMP or when
     * another tenant of a shared access point publishes its own URL under the shared certificate.
     * A security policy without signing and encryption compares no certificate. This is not the normal
     * static PARTY_TO path, which resolves locally without SMP. The validator itself makes no writes.
     */
    public void validateStaticReceiver(Party staticReceiver, EndpointInfo endpointInfo, PartyEndpointInfo partyEndpointInfo,
                                        SecurityProfileConfiguration configuration, String messageId) throws EbMS3Exception {
        final List<StaticCertificateMismatch> certificateMismatches = findStaticCertificateMismatches(staticReceiver, endpointInfo, partyEndpointInfo, configuration, messageId);
        final List<String> differences = describeCertificateMismatches(certificateMismatches);
        rejectDifferences(staticReceiver, differences, messageId);
        LOG.info("Reusing static receiver [{}]: required certificates are identical to SMP; its URL [{}] is not compared with the SMP URL [{}]; static configuration and certificates are preserved",
                staticReceiver.getName(), staticReceiver.getEndpoint(), endpointInfo.getAddress());
    }

    /**
     * Compares the certificates required by the effective sending profile with the static party's truststore
     * entries and returns one mismatch per missing or different certificate. Returns an empty list when all
     * required certificates are identical or the security policy requires none. Reads the truststore only.
     */
    public List<StaticCertificateMismatch> findStaticCertificateMismatches(Party staticReceiver, EndpointInfo endpointInfo, PartyEndpointInfo partyEndpointInfo,
                                                                           SecurityProfileConfiguration configuration, String messageId) throws EbMS3Exception {
        final List<StaticCertificateMismatch> mismatches = new ArrayList<>();
        if (policyService.isNoSecurityPolicy(configuration)) {
            LOG.debug("No certificate comparison required by the security policy for static receiver [{}]", staticReceiver.getName());
            return mismatches;
        }
        compareRequiredStaticCertificates(staticReceiver, endpointInfo, partyEndpointInfo, configuration, messageId, mismatches);
        return mismatches;
    }

    /**
     * Tells whether the local access point's truststore still holds a certificate other than that of the active
     * local key pair, for a certificate purpose required by the effective sending profile. That is the state
     * after the access point's key pair was renewed and before discovery replaced the truststore entry.
     * A lookup cached before the renewal carries the same previous certificate as the truststore, so comparing
     * those two with each other does not reveal the renewal; this comparison does.
     * A legacy configuration uses one alias and one private key for signing and encryption, so the pair is
     * compared once, as the static certificate comparison does; a configured profile compares each enabled
     * purpose. Returns false when the security policy requires no certificate, and for a purpose whose local
     * key pair certificate or truststore entry is absent, because neither shows a renewal.
     * Reads the truststore and the keystore only.
     */
    public boolean isTruststoreOutdatedForLocalKeyPair(Party localAccessPoint, SecurityProfileConfiguration configuration,
                                                       String messageId) throws EbMS3Exception {
        if (policyService.isNoSecurityPolicy(configuration)) {
            LOG.debug("No certificate is required by the security policy for the local access point [{}]", localAccessPoint.getName());
            return false;
        }
        if (configuration.isLegacyConfiguration()) {
            if (!configuration.isSignatureEnabled() && !configuration.isEncryptionEnabled()) {
                LOG.debug("Signature and encryption are disabled: no legacy certificate of the local access point [{}] to compare", localAccessPoint.getName());
                return false;
            }
            // This runs for every message sent to the local access point, so the shared legacy pair is read once.
            final CertificatePurpose purpose = configuration.isSignatureEnabled() ? CertificatePurpose.SIGN : CertificatePurpose.ENCRYPT;
            LOG.debug("Legacy configuration: comparing the shared certificate of the local access point [{}] once, for purpose [{}]", localAccessPoint.getName(), purpose);
            return isTruststoreEntryOutdatedForLocalKeyPair(localAccessPoint, configuration, purpose, messageId);
        }
        if (configuration.isSignatureEnabled()
                && isTruststoreEntryOutdatedForLocalKeyPair(localAccessPoint, configuration, CertificatePurpose.SIGN, messageId)) {
            return true;
        }
        if (configuration.isEncryptionEnabled()
                && isTruststoreEntryOutdatedForLocalKeyPair(localAccessPoint, configuration, CertificatePurpose.ENCRYPT, messageId)) {
            return true;
        }
        return false;
    }

    /**
     * Compares, for one purpose, the local access point's truststore entry with the certificate of the active
     * local key pair, using full certificate equality. Returns true only when both exist and differ.
     */
    private boolean isTruststoreEntryOutdatedForLocalKeyPair(Party localAccessPoint, SecurityProfileConfiguration configuration,
                                                             CertificatePurpose purpose, String messageId) throws EbMS3Exception {
        final X509Certificate localKeyPairCertificate = certificateResolver.getLocalKeyPairCertificate(configuration, purpose, messageId);
        if (localKeyPairCertificate == null) {
            LOG.debug("No local key pair certificate for purpose [{}]; the truststore entry of [{}] cannot be compared with it", purpose, localAccessPoint.getName());
            return false;
        }
        final String alias = securityProfileService.getCertificateAliasForPurpose(localAccessPoint.getName(), configuration, purpose);
        final X509Certificate truststoreCertificate = certificateResolver.getCertificateFromTruststore(alias, messageId);
        if (truststoreCertificate == null) {
            LOG.debug("Truststore alias [{}] of the local access point [{}] has no [{}] certificate to compare", alias, localAccessPoint.getName(), purpose);
            return false;
        }
        final boolean outdated = !localKeyPairCertificate.equals(truststoreCertificate);
        LOG.debug("Truststore alias [{}] of the local access point [{}] holds a [{}] certificate other than that of the active local key pair: [{}]",
                alias, localAccessPoint.getName(), purpose, outdated);
        return outdated;
    }

    /** Builds the purpose/alias-specific reason reported for each certificate mismatch. */
    private List<String> describeCertificateMismatches(List<StaticCertificateMismatch> certificateMismatches) {
        final List<String> descriptions = new ArrayList<>();
        for (StaticCertificateMismatch mismatch : certificateMismatches) {
            descriptions.add(mismatch.getPurpose() + " certificate differs or is missing (static alias: " + mismatch.getAlias() + ")");
        }
        return descriptions;
    }

    /** Reports all detected differences as one EBMS:0010 with the triggering message ID; does nothing when there are none. */
    private void rejectDifferences(Party staticReceiver, List<String> differences, String messageId) throws EbMS3Exception {
        if (differences.isEmpty()) {
            return;
        }
        final String reason = "SMP result conflicts with static party [" + staticReceiver.getName() + "]: " + String.join("; ", differences);
        LOG.error("Rejecting FINAL_RECIPIENT discovery before configuration changes: [{}]", reason);
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                .message(reason)
                .refToMessageId(messageId)
                .mshRole(MSHRole.SENDING)
                .build();
    }

    /**
     * Collects mismatches only for enabled certificate purposes. Legacy SIGN and ENCRYPT use the
     * same alias and discovered signing certificate, so compare once if either purpose is enabled.
     * Configured profiles retain separate purpose checks, matching discovery certificate installation.
     */
    private void compareRequiredStaticCertificates(Party staticReceiver, EndpointInfo endpointInfo, PartyEndpointInfo partyEndpointInfo,
                                                   SecurityProfileConfiguration configuration, String messageId, List<StaticCertificateMismatch> mismatches) throws EbMS3Exception {
        if (configuration.isLegacyConfiguration()) {
            if (!configuration.isSignatureEnabled() && !configuration.isEncryptionEnabled()) {
                LOG.debug("Signature and encryption are disabled: skipping legacy static certificate comparison for [{}]", staticReceiver.getName());
                return;
            }
            final CertificatePurpose purpose = configuration.isSignatureEnabled() ? CertificatePurpose.SIGN : CertificatePurpose.ENCRYPT;
            compareStaticCertificate(staticReceiver, configuration, purpose,
                    partyEndpointInfo.getSignatureX509Certificate(), messageId, mismatches);
            LOG.debug("Legacy certificate comparison completed for [{}]; SIGN and ENCRYPT share the same alias and discovered certificate", staticReceiver.getName());
            return;
        }
        if (configuration.isSignatureEnabled()) {
            compareStaticCertificate(staticReceiver, configuration, CertificatePurpose.SIGN,
                    partyEndpointInfo.getSignatureX509Certificate(), messageId, mismatches);
        } else {
            LOG.debug("Signature is disabled: skipping static SIGN certificate comparison for [{}]", staticReceiver.getName());
        }
        if (configuration.isEncryptionEnabled()) {
            final X509Certificate encryptionCertificate = certificateResolver.getEncryptionCertificate(endpointInfo.getCertificates());
            compareStaticCertificate(staticReceiver, configuration, CertificatePurpose.ENCRYPT,
                    encryptionCertificate, messageId, mismatches);
        } else {
            LOG.debug("Encryption is disabled: skipping static ENCRYPT certificate comparison for [{}]", staticReceiver.getName());
        }
    }

    /**
     * Resolves the static party's actual profile/purpose alias and compares full certificate equality,
     * not CN or public-key equality alone. Adds a purpose/alias-specific mismatch for missing or different
     * certificates so the caller can report all detected differences without overwriting the static entry.
     */
    private void compareStaticCertificate(Party staticReceiver, SecurityProfileConfiguration configuration, CertificatePurpose purpose,
                                          X509Certificate discoveredCertificate, String messageId, List<StaticCertificateMismatch> mismatches) throws EbMS3Exception {
        final String alias = securityProfileService.getCertificateAliasForPurpose(staticReceiver.getName(), configuration, purpose);
        final X509Certificate staticCertificate = certificateResolver.getCertificateFromTruststore(alias, messageId);
        if (staticCertificate == null || discoveredCertificate == null || !staticCertificate.equals(discoveredCertificate)) {
            LOG.debug("Static receiver [{}] required [{}] certificate at alias [{}] differs from SMP or is missing", staticReceiver.getName(), purpose, alias);
            final StaticCertificateMismatch mismatch = new StaticCertificateMismatch(purpose, alias, staticCertificate, discoveredCertificate);
            mismatches.add(mismatch);
            return;
        }
        LOG.debug("Static receiver [{}] required [{}] certificate at alias [{}] matches SMP", staticReceiver.getName(), purpose, alias);
    }

}
