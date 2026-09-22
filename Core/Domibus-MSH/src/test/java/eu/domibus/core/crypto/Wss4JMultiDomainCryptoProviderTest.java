package eu.domibus.core.crypto;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.InputStream;
import java.security.Provider;
import java.security.Security;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_PKCS11_PROVIDER_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_SIGNATURE_KEY_IDENTIFIER;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * EDELIVERY-17258: a certificate received in a message (e.g. a BinarySecurityToken referenced with DirectReference) must be
 * parsed whatever the signature key identifier of the receiver and whether its keys are in an HSM.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 *
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class Wss4JMultiDomainCryptoProviderTest {

    /**
     * Like SunPKCS11, the provider has no X.509 CertificateFactory.
     */
    private static final String PKCS11_PROVIDER_NAME = "Wss4JMultiDomainCryptoProviderTest-PKCS11";

    private static final String CERTIFICATE = "eu/domibus/core/certificate/certificate.pem";

    @Mock
    MultiDomainCryptoService certificateProvider;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @BeforeAll
    static void registerPkcs11Provider() {
        // loads the messages of WSSecurityException
        WSSConfig.init();
        Security.addProvider(new Provider(PKCS11_PROVIDER_NAME, "1.0", "PKCS11 provider without X.509 CertificateFactory") {
        });
    }

    @AfterAll
    static void removePkcs11Provider() {
        Security.removeProvider(PKCS11_PROVIDER_NAME);
    }

    @BeforeEach
    void setUp() {
        Mockito.when(domibusPropertyProvider.getProperty(DOMIBUS_EXTENSION_IAM_PKCS11_PROVIDER_NAME)).thenReturn(PKCS11_PROVIDER_NAME);
    }

    @ParameterizedTest
    @ValueSource(strings = {"IssuerSerial", "SKIKeyIdentifier", "DirectReference"})
    void loadCertificate_hsmDomain(String signatureKeyIdentifier) throws Exception {
        Wss4JMultiDomainCryptoProvider cryptoProvider = newCryptoProvider(true, signatureKeyIdentifier);

        assertEquals(expectedCertificate(), loadCertificate(cryptoProvider));
    }

    @ParameterizedTest
    @ValueSource(strings = {"IssuerSerial", "SKIKeyIdentifier", "DirectReference"})
    void loadCertificate_fileKeystoreDomain(String signatureKeyIdentifier) throws Exception {
        Wss4JMultiDomainCryptoProvider cryptoProvider = newCryptoProvider(false, signatureKeyIdentifier);

        assertEquals(expectedCertificate(), loadCertificate(cryptoProvider));
    }

    /**
     * Scenario 1 of the ticket, without restart: SKIKeyIdentifier, then DirectReference, then SKIKeyIdentifier again.
     */
    @Test
    void loadCertificate_hsmDomain_signatureKeyIdentifierChangedAtRuntime() throws Exception {
        Wss4JMultiDomainCryptoProvider cryptoProvider = newCryptoProvider(true, "SKIKeyIdentifier");
        X509Certificate expected = expectedCertificate();

        assertEquals(expected, loadCertificate(cryptoProvider));

        Mockito.when(domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_SIGNATURE_KEY_IDENTIFIER)).thenReturn("DirectReference");
        assertEquals(expected, loadCertificate(cryptoProvider));

        Mockito.when(domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_SIGNATURE_KEY_IDENTIFIER)).thenReturn("SKIKeyIdentifier");
        assertEquals(expected, loadCertificate(cryptoProvider));
    }

    /**
     * The keys stay in the HSM: the decryption of the encrypted key must use the PKCS#11 provider whatever the signature key
     * identifier.
     */
    @ParameterizedTest
    @ValueSource(strings = {"IssuerSerial", "SKIKeyIdentifier", "DirectReference"})
    void getCryptoProvider_hsmDomain(String signatureKeyIdentifier) {
        Wss4JMultiDomainCryptoProvider cryptoProvider = newCryptoProvider(true, signatureKeyIdentifier);

        assertEquals(PKCS11_PROVIDER_NAME, cryptoProvider.getCryptoProvider());
    }

    @ParameterizedTest
    @ValueSource(strings = {"IssuerSerial", "SKIKeyIdentifier", "DirectReference"})
    void getCryptoProvider_fileKeystoreDomain(String signatureKeyIdentifier) {
        Wss4JMultiDomainCryptoProvider cryptoProvider = newCryptoProvider(false, signatureKeyIdentifier);

        assertEquals(null, cryptoProvider.getCryptoProvider());
    }

    private Wss4JMultiDomainCryptoProvider newCryptoProvider(boolean hsmDomain, String signatureKeyIdentifier) {
        Mockito.when(domibusPropertyProvider.isHsmDomain()).thenReturn(hsmDomain);
        Mockito.when(domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_SIGNATURE_KEY_IDENTIFIER)).thenReturn(signatureKeyIdentifier);

        Wss4JMultiDomainCryptoProvider cryptoProvider = new Wss4JMultiDomainCryptoProvider();
        cryptoProvider.certificateProvider = certificateProvider;
        cryptoProvider.domainProvider = domainProvider;
        cryptoProvider.domibusPropertyProvider = domibusPropertyProvider;
        return cryptoProvider;
    }

    private X509Certificate loadCertificate(Wss4JMultiDomainCryptoProvider cryptoProvider) throws Exception {
        try (InputStream in = certificateStream()) {
            return cryptoProvider.loadCertificate(in);
        }
    }

    private X509Certificate expectedCertificate() throws Exception {
        try (InputStream in = certificateStream()) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
    }

    private InputStream certificateStream() {
        return getClass().getClassLoader().getResourceAsStream(CERTIFICATE);
    }
}
