package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.MapUtils;
import org.springframework.stereotype.Service;

import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Resolves discovery certificates by configured SMP purpose and reads domain truststore aliases.
 * Does not write certificates or retain domain-specific state.
 */
@Service
public class DynamicDiscoveryCertificateResolver {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryCertificateResolver.class);

    private final DomainContextProvider domainProvider;
    private final MultiDomainCryptoService multiDomainCertificateProvider;
    private final DomibusPropertyProvider domibusPropertyProvider;

    public DynamicDiscoveryCertificateResolver(DomainContextProvider domainProvider,
                                               MultiDomainCryptoService multiDomainCertificateProvider,
                                               DomibusPropertyProvider domibusPropertyProvider) {
        this.domainProvider = domainProvider;
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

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

}
