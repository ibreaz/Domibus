package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigInteger;
import java.security.cert.X509Certificate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies when the shared local access point's truststore entries are replaced after a certificate renewal:
 * only when the SMP certificate equals the certificate of the active local key pair, and never from a lookup
 * that still carries the previous certificate.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DynamicDiscoveryCertificateStoreServiceTest {

    private static final Domain DOMAIN = new Domain("tenant-a", "tenant-a");

    private static final String LOCAL_ACCESS_POINT_NAME = "blue_gw";

    private static final String SIGN_ALIAS = "blue_gw_rsa_sign";

    private static final String ENCRYPT_ALIAS = "blue_gw_rsa_encrypt";

    private static final String MESSAGE_ID = "message-1@domibus.eu";

    private static final String CERTIFICATE_SUBJECT = "CN=" + LOCAL_ACCESS_POINT_NAME + ",OU=Domibus,O=eDelivery,C=EU";

    @Mock
    private DynamicDiscoveryCertificateResolver dynamicDiscoveryCertificateResolver;

    @Mock
    private SecurityProfileService securityProfileService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private MultiDomainCryptoService multiDomainCryptoService;

    private final PKIUtil pkiUtil = new PKIUtil();

    /** Same CN, different key pairs: the certificate before and after the renewal. */
    private final X509Certificate previousCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774111), CERTIFICATE_SUBJECT);

    private final X509Certificate renewedCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774112), CERTIFICATE_SUBJECT);

    private final X509Certificate renewedEncryptionCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774113), CERTIFICATE_SUBJECT);

    private final SecurityProfileConfiguration securityProfileConfiguration = new SecurityProfileConfiguration();

    private DynamicDiscoveryCertificateStoreService dynamicDiscoveryCertificateStoreService;

    /** The keystore has already been renewed: the active local key pairs carry the renewed certificates. */
    @BeforeEach
    void setUp() throws EbMS3Exception {
        dynamicDiscoveryCertificateStoreService = new DynamicDiscoveryCertificateStoreService(dynamicDiscoveryCertificateResolver,
                securityProfileService, domainContextProvider, multiDomainCryptoService);
        when(domainContextProvider.getCurrentDomain()).thenReturn(DOMAIN);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID))
                .thenReturn(renewedCertificate);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.ENCRYPT, MESSAGE_ID))
                .thenReturn(renewedEncryptionCertificate);
    }

    /** The truststore holds the previous certificate and SMP publishes the certificate of the renewed key pair. */
    @Test
    void replacesEntryWhenSmpCertificateEqualsActiveLocalKeyPair() throws EbMS3Exception {
        final StaticCertificateMismatch mismatch = new StaticCertificateMismatch(CertificatePurpose.SIGN, SIGN_ALIAS, previousCertificate, renewedCertificate);

        dynamicDiscoveryCertificateStoreService.replaceRenewedLocalAccessPointCertificates(LOCAL_ACCESS_POINT_NAME,
                List.of(mismatch), securityProfileConfiguration, MESSAGE_ID);

        verify(multiDomainCryptoService).addCertificateToTrustStore(DOMAIN, renewedCertificate, SIGN_ALIAS, true);
    }

    /**
     * Another node already replaced the entry with the renewed certificate; this node evaluates a lookup
     * cached before the renewal. The previous certificate must not be written back.
     */
    @Test
    void staleLookupDoesNotRestorePreviousCertificate() throws EbMS3Exception {
        final StaticCertificateMismatch mismatch = new StaticCertificateMismatch(CertificatePurpose.SIGN, SIGN_ALIAS, renewedCertificate, previousCertificate);

        dynamicDiscoveryCertificateStoreService.replaceRenewedLocalAccessPointCertificates(LOCAL_ACCESS_POINT_NAME,
                List.of(mismatch), securityProfileConfiguration, MESSAGE_ID);

        verifyTruststoreUnchanged();
    }

    /** Replacement renews an existing entry; it does not create a missing one. */
    @Test
    void doesNotCreateMissingEntry() throws EbMS3Exception {
        final StaticCertificateMismatch mismatch = new StaticCertificateMismatch(CertificatePurpose.SIGN, SIGN_ALIAS, null, renewedCertificate);

        dynamicDiscoveryCertificateStoreService.replaceRenewedLocalAccessPointCertificates(LOCAL_ACCESS_POINT_NAME,
                List.of(mismatch), securityProfileConfiguration, MESSAGE_ID);

        verifyTruststoreUnchanged();
    }

    /** With separate SIGN and ENCRYPT certificates, both entries are replaced when both equal the local key pairs. */
    @Test
    void replacesSignAndEncryptEntriesTogether() throws EbMS3Exception {
        final StaticCertificateMismatch signMismatch = new StaticCertificateMismatch(CertificatePurpose.SIGN, SIGN_ALIAS, previousCertificate, renewedCertificate);
        final StaticCertificateMismatch encryptMismatch = new StaticCertificateMismatch(CertificatePurpose.ENCRYPT, ENCRYPT_ALIAS, previousCertificate, renewedEncryptionCertificate);

        dynamicDiscoveryCertificateStoreService.replaceRenewedLocalAccessPointCertificates(LOCAL_ACCESS_POINT_NAME,
                List.of(signMismatch, encryptMismatch), securityProfileConfiguration, MESSAGE_ID);

        verify(multiDomainCryptoService).addCertificateToTrustStore(DOMAIN, renewedCertificate, SIGN_ALIAS, true);
        verify(multiDomainCryptoService).addCertificateToTrustStore(DOMAIN, renewedEncryptionCertificate, ENCRYPT_ALIAS, true);
    }

    /** SIGN is a renewal but ENCRYPT is not the local key pair certificate: nothing is written, not even SIGN. */
    @Test
    void partlyMatchingResultChangesNothing() throws EbMS3Exception {
        final StaticCertificateMismatch signMismatch = new StaticCertificateMismatch(CertificatePurpose.SIGN, SIGN_ALIAS, previousCertificate, renewedCertificate);
        final StaticCertificateMismatch encryptMismatch = new StaticCertificateMismatch(CertificatePurpose.ENCRYPT, ENCRYPT_ALIAS, previousCertificate, previousCertificate);

        dynamicDiscoveryCertificateStoreService.replaceRenewedLocalAccessPointCertificates(LOCAL_ACCESS_POINT_NAME,
                List.of(signMismatch, encryptMismatch), securityProfileConfiguration, MESSAGE_ID);

        verifyTruststoreUnchanged();
    }

    private void verifyTruststoreUnchanged() {
        verify(multiDomainCryptoService, never()).addCertificateToTrustStore(any(), any(), anyString(), anyBoolean());
    }

}
