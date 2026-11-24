package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Resolves discovery certificates by configured SMP purpose and reads domain truststore aliases and
 * the certificates of the local key pairs. Does not write certificates or retain domain-specific state.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicDiscoveryCertificateResolver {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryCertificateResolver.class);

    private final DomainContextProvider domainProvider;
    private final MultiDomainCryptoService multiDomainCertificateProvider;
    private final DomibusPropertyProvider domibusPropertyProvider;

    /** Wires shared certificate selection and domain-store access without retaining a tenant's certificates. */
    public DynamicDiscoveryCertificateResolver(DomainContextProvider domainProvider,
                                               MultiDomainCryptoService multiDomainCertificateProvider,
                                               DomibusPropertyProvider domibusPropertyProvider) {
        this.domainProvider = domainProvider;
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    /**
     * Extracted from DynamicDiscoveryPModeProvider for reuse by discovery validation. Reads the
     * exact alias in the current domain; maps store access failures to a message-correlated
     * EBMS:0003. A missing certificate remains null so the caller can decide whether to restore or reject.
     */
    public X509Certificate getCertificateFromTruststore(String alias, String messageId) throws EbMS3Exception {
        Domain currentDomain = domainProvider.getCurrentDomain();
        try {
            return multiDomainCertificateProvider.getCertificateFromTruststore(currentDomain, alias);
        } catch (final KeyStoreException e) {
            LOG.error("Error while checking if public certificate for party [" + alias + "] is in the truststore", e);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Error while checking if public certificate for party [" + alias + "] is in the truststore")
                    .refToMessageId(messageId)
                    .cause(e)
                    .build();
        }
    }

    /**
     * Extracted from DynamicDiscoveryPModeProvider to share its existing SMP certificate selection.
     * Keeps the single-certificate fallback regardless of its map key; with multiple entries, selects
     * the configured signature type. Returns null if unavailable; does not perform PKI validation.
     */
    public X509Certificate getSignatureCertificate(Map<String, X509Certificate> certificates) {
        if (MapUtils.isEmpty(certificates)) {
            LOG.debug("No certificates found in the list of SMP certificates");
            return null;
        }
        if (certificates.size() == 1) {
            LOG.debug("Found only one certificate in the list of SMP certificates. Getting the certificate for signature");
            return certificates.values().iterator().next();
        }

        final String certificateTypeSignature = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_SIGNATURE);
        final X509Certificate signatureX509Certificate = certificates.get(certificateTypeSignature);
        if (signatureX509Certificate == null) {
            LOG.error("No certificate found in the list of SMP certificates for type [{}]", certificateTypeSignature);
        }
        return signatureX509Certificate;
    }

    /**
     * Extracted from DynamicDiscoveryPModeProvider so static comparison and discovery writes use
     * the same selection. Keeps the single-certificate fallback; otherwise tries the configured
     * encryption type, then exchange type. Returns null if neither exists. This selects a certificate;
     * it does not itself validate KeyUsage, algorithms or the authenticity of the SMP document.
     */
    public X509Certificate getEncryptionCertificate(Map<String, X509Certificate> certificates) {
        if (MapUtils.isEmpty(certificates)) {
            LOG.debug("No certificates found in the list of SMP certificates");
            return null;
        }
        if (certificates.size() == 1) {
            LOG.debug("Found only one certificate in the list of SMP certificates. Getting the certificate for encryption");
            return certificates.values().iterator().next();
        }

        final String certificateTypeEncryption = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_ENCRYPTION);
        final X509Certificate encryptionX509Certificate = certificates.get(certificateTypeEncryption);
        if (encryptionX509Certificate != null) {
            LOG.debug("Found encryption certificate [{}] for type [{}]", encryptionX509Certificate, certificateTypeEncryption);
            return encryptionX509Certificate;
        } else {
            LOG.debug("No certificate found in the list of SMP certificates for type [{}]", certificateTypeEncryption);
        }

        final String certificateTypeExchange = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_EXCHANGE);
        final X509Certificate exchangeX509Certificate = certificates.get(certificateTypeExchange);
        if (exchangeX509Certificate != null) {
            LOG.debug("Found exchange certificate [{}] for type [{}]", exchangeX509Certificate, certificateTypeExchange);
            return exchangeX509Certificate;
        } else {
            LOG.debug("No certificate found in the list of SMP certificates for type [{}]", certificateTypeExchange);
        }

        return null;
    }

    /**
     * Reads from the current domain's keystore the certificate of the local key pair that the security
     * profile uses for the given purpose: the signature private key for SIGN, otherwise the decryption
     * private key, which is the key a message encrypted for this access point is decrypted with.
     * A legacy configuration uses the same private key alias for both. Returns null when no alias is
     * configured or the keystore has no such entry; maps store access failures to a message-correlated EBMS:0003.
     */
    public X509Certificate getLocalKeyPairCertificate(SecurityProfileConfiguration configuration, CertificatePurpose purpose,
                                                      String messageId) throws EbMS3Exception {
        String privateKeyAlias = configuration.getEncryptionPrivateKeyAlias();
        if (purpose == CertificatePurpose.SIGN) {
            privateKeyAlias = configuration.getSignaturePrivateKeyAlias();
        }
        if (StringUtils.isBlank(privateKeyAlias)) {
            LOG.debug("No local private key alias is configured for purpose [{}]", purpose);
            return null;
        }
        Domain currentDomain = domainProvider.getCurrentDomain();
        try {
            final X509Certificate localKeyPairCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(currentDomain, privateKeyAlias);
            if (localKeyPairCertificate == null) {
                LOG.debug("No certificate found in the keystore for local private key alias [{}] and purpose [{}]", privateKeyAlias, purpose);
            }
            return localKeyPairCertificate;
        } catch (final KeyStoreException e) {
            LOG.error("Error while reading the certificate of the local private key [" + privateKeyAlias + "] from the keystore", e);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Error while reading the certificate of the local private key [" + privateKeyAlias + "] from the keystore")
                    .refToMessageId(messageId)
                    .cause(e)
                    .build();
        }
    }

}
