package eu.domibus.core.security;

import eu.domibus.api.security.AuthenticationException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.Mockito.*;

import java.security.cert.X509Certificate;

import static eu.domibus.test.common.CertificateTestUtils.loadCertificateFromPKCS12File;
import eu.domibus.core.certificate.CertificateServiceImpl;
import eu.domibus.core.certificate.revocation.CertificateRevocationCheckService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * @author idragusa
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class X509CertificateServiceImplTest {

    @InjectMocks
    X509CertificateServiceImpl securityX509CertificateServiceImpl;
    @Mock
    private CertificateServiceImpl certificateService;
    @Mock
    CertificateRevocationCheckService certificateRevocationCheckService;

    private static final String RESOURCE_PATH = "src/test/resources/eu/domibus/ebms3/common/dao/DynamicDiscoveryPModeProviderTest/";
    private static final String TEST_KEYSTORE = "testkeystore.p12";
    private static final String ALIAS_CN_AVAILABLE = "cn_available";
    private static final String TEST_KEYSTORE_PASSWORD = "test123";

    private static final String EXPIRED_KEYSTORE = "expired_gateway_keystore.p12";
    private static final String EXPIRED_ALIAS = "blue_gw";
    private static final String EXPIRED_KEYSTORE_PASSWORD = "test123";


    @Test
    public void verifyCertificateTest() {
        X509Certificate[] certificates = createCertificates(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(certificateRevocationCheckService.isCertificateValid(certificates[0])).thenReturn(true);

        securityX509CertificateServiceImpl.validateClientX509Certificates(certificates);
        verify(certificateRevocationCheckService, times(1)).isCertificateValid(certificates[0]);
    }

    @Test
    void verifyCertificateRevokedTest() {
        X509Certificate[] certificates = createCertificates(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(certificateRevocationCheckService.isCertificateValid(certificates[0])).thenReturn(false);

        Assertions.assertThrows(AuthenticationException.class,
                () -> securityX509CertificateServiceImpl.validateClientX509Certificates(certificates));
        verify(certificateRevocationCheckService, times(1)).isCertificateValid(certificates[0]);
    }

    @Test
    void verifyCertificateExpiredTest() {
        X509Certificate[] certificates = createCertificates(RESOURCE_PATH + EXPIRED_KEYSTORE, EXPIRED_ALIAS, EXPIRED_KEYSTORE_PASSWORD);
        Assertions.assertThrows(AuthenticationException.class,
                () -> securityX509CertificateServiceImpl.validateClientX509Certificates(certificates));
        verify(certificateRevocationCheckService, never()).isCertificateValid(certificates[0]);
    }

    private X509Certificate[] createCertificates(String keystore_path, String alias, String password) {
        X509Certificate certificate = loadCertificateFromPKCS12File(keystore_path, alias, password);
        assertNotNull(certificate);
        X509Certificate[] certificates = new X509Certificate[1];
        certificates[0] = certificate;
        return certificates;
    }

}
