package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;

/**
 * Installs discovered certificates using the effective sending profile and its purpose-specific aliases.
 * Extracted from {@link DynamicDiscoveryPModeProvider} to keep truststore writes separate from
 * PMode registration. The provider selects the security profile, reuses static parties unchanged and checks
 * whether certificate aliases are required by other parties or local keys. The only static entries it writes
 * are those of the shared local access point after its certificate was renewed.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicDiscoveryCertificateStoreService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryCertificateStoreService.class);

    private final DynamicDiscoveryCertificateResolver certificateResolver;
    private final SecurityProfileService securityProfileService;
    private final DomainContextProvider domainProvider;
    private final MultiDomainCryptoService multiDomainCertificateProvider;

    /** Reuses existing selection, alias and domain-store services without adding transaction or locking boundaries. */
    public DynamicDiscoveryCertificateStoreService(DynamicDiscoveryCertificateResolver certificateResolver,
                                                   SecurityProfileService securityProfileService,
                                                   DomainContextProvider domainProvider,
                                                   MultiDomainCryptoService multiDomainCertificateProvider) {
        this.certificateResolver = certificateResolver;
        this.securityProfileService = securityProfileService;
        this.domainProvider = domainProvider;
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
    }

    /**
     * Resolves required encryption certificate before the first write so an incomplete bundle cannot
     * install SIGN alone. Preserves legacy single-alias handling and configured SIGN/ENCRYPT aliases;
     * sequential store writes are not atomic. The caller must first check that aliases are not required by other parties or local keys and
     * exclude static receivers whose certificates must not be rewritten.
     *
     * @param securityProfileConfiguration effective sending profile resolved by the PMode provider
     * @param signatureCertificate discovered signing certificate
     * @param certificateAliasBase resolved receiver's internal PMode name, not its PartyId or certificate CN
     * @param allCertificates discovered certificates keyed by SMP purpose
     * @throws EbMS3Exception when required encryption certificate is missing
     */
    public void addInTruststoreCertificatesReceivedFromSmp(SecurityProfileConfiguration securityProfileConfiguration,
                                                            X509Certificate signatureCertificate,
                                                            String certificateAliasBase,
                                                            Map<String, X509Certificate> allCertificates) throws EbMS3Exception {
        X509Certificate encryptionCertificate = null;
        if (!securityProfileConfiguration.isLegacyConfiguration() && securityProfileConfiguration.isEncryptionEnabled()) {
            encryptionCertificate = certificateResolver.getEncryptionCertificate(allCertificates);
            if (encryptionCertificate == null) {
                LOG.error("Rejecting SMP certificates for alias base [{}]: required encryption certificate is missing; truststore has not been modified", certificateAliasBase);
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                        .message("Could not find the encryption certificate")
                        .mshRole(MSHRole.SENDING)
                        .build();
            }
            LOG.debug("Resolved the required encryption certificate for alias base [{}] before writing SMP certificates", certificateAliasBase);
        }

        final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(certificateAliasBase, securityProfileConfiguration, CertificatePurpose.SIGN);
        addCertificate(signatureAlias, signatureCertificate);
        if (!securityProfileConfiguration.isLegacyConfiguration() && securityProfileConfiguration.isEncryptionEnabled()) {
            final String encryptionAlias = securityProfileService.getCertificateAliasForPurpose(certificateAliasBase, securityProfileConfiguration, CertificatePurpose.ENCRYPT);
            addCertificate(encryptionAlias, encryptionCertificate);
        }
    }

    /**
     * Writes one public certificate to the current domain through the existing crypto service.
     * Extracted from DynamicDiscoveryPModeProvider; preserves alias replacement and store signaling.
     */
    private void addCertificate(String alias, final X509Certificate certificate) {
        //we log with info level since this is a critical operation; we exclude the certificate being logged to avoid log pollution
        LOG.info("Adding public certificate with alias [{}] to the truststore", alias);
        LOG.debug("Adding public certificate [{}] with alias [{}] to the truststore", certificate, alias);

        Domain currentDomain = domainProvider.getCurrentDomain();
        boolean added = multiDomainCertificateProvider.addCertificateToTrustStore(currentDomain, certificate, alias, true);
        if (added) {
            LOG.info("Added public certificate with alias [{}] to the truststore for domain [{}]", alias, currentDomain);
        }
    }

    /**
     * Replaces the shared local access point's truststore entries after its certificate was renewed.
     * A tenant keeps the access point's previous certificate in its truststore until this runs, so SMP
     * publishes a certificate that differs from the entry. The entries are replaced only when, for every
     * mismatch, an entry already exists and the SMP certificate exactly equals the certificate of the
     * active local key pair used for that purpose. All mismatches are checked before the first write, so
     * a partly matching SMP result changes nothing.
     * <p>
     * Ordering that this prevents: the keystore is renewed, one cluster node discovers the renewed SMP
     * certificate and replaces the entry, then another node evaluates a lookup it cached before the renewal.
     * That lookup still carries the previous certificate, which no longer equals the active local key pair
     * certificate, so it is never written back. The caller validates the certificates afterwards and rejects
     * the discovery when mismatches remain.
     *
     * @param localAccessPointName internal PMode name of the local gateway party, used for logging
     * @param certificateMismatches required certificates that are missing or differ in the truststore
     * @param securityProfileConfiguration effective sending profile that identifies the local private keys
     * @param messageId triggering message, used to correlate keystore access errors
     */
    public void replaceRenewedLocalAccessPointCertificates(String localAccessPointName,
                                                            List<StaticCertificateMismatch> certificateMismatches,
                                                            SecurityProfileConfiguration securityProfileConfiguration,
                                                            String messageId) throws EbMS3Exception {
        if (certificateMismatches.isEmpty()) {
            LOG.debug("Truststore certificates of the shared local access point [{}] equal the SMP certificates; nothing to replace", localAccessPointName);
            return;
        }
        for (StaticCertificateMismatch mismatch : certificateMismatches) {
            final boolean renewedLocalCertificate = isRenewedLocalKeyPairCertificate(mismatch, securityProfileConfiguration, messageId);
            if (!renewedLocalCertificate) {
                LOG.warn("Keeping the truststore entries of the shared local access point [{}]: the SMP [{}] certificate for alias [{}] is not a renewal of the active local key pair",
                        localAccessPointName, mismatch.getPurpose(), mismatch.getAlias());
                return;
            }
        }
        for (StaticCertificateMismatch mismatch : certificateMismatches) {
            LOG.info("Replacing the truststore entry [{}] of the shared local access point [{}]: the SMP [{}] certificate equals the renewed certificate of the active local key pair",
                    mismatch.getAlias(), localAccessPointName, mismatch.getPurpose());
            addCertificate(mismatch.getAlias(), mismatch.getDiscoveredCertificate());
        }
    }

    /**
     * Decides whether a mismatch is the renewal of the local certificate: the truststore still holds an
     * entry for the alias, and the SMP certificate exactly equals the certificate of the active local key pair.
     * A missing entry is not created here, and a certificate that merely shares the CN is not accepted.
     */
    private boolean isRenewedLocalKeyPairCertificate(StaticCertificateMismatch mismatch,
                                                     SecurityProfileConfiguration securityProfileConfiguration,
                                                     String messageId) throws EbMS3Exception {
        if (mismatch.getTruststoreCertificate() == null) {
            LOG.debug("Truststore alias [{}] has no certificate to replace", mismatch.getAlias());
            return false;
        }
        if (mismatch.getDiscoveredCertificate() == null) {
            LOG.debug("SMP published no [{}] certificate for alias [{}]", mismatch.getPurpose(), mismatch.getAlias());
            return false;
        }
        final X509Certificate localKeyPairCertificate = certificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, mismatch.getPurpose(), messageId);
        if (localKeyPairCertificate == null) {
            LOG.debug("No active local key pair certificate found for purpose [{}]", mismatch.getPurpose());
            return false;
        }
        final boolean sameCertificate = localKeyPairCertificate.equals(mismatch.getDiscoveredCertificate());
        LOG.debug("SMP [{}] certificate for alias [{}] equals the active local key pair certificate: [{}]", mismatch.getPurpose(), mismatch.getAlias(), sameCertificate);
        return sameCertificate;
    }

}
