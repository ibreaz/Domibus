package eu.domibus.core.certificate;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.DomibusCertificateException;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;

import static eu.domibus.core.certificate.CertificateHelper.StoreType.JKS;
import static eu.domibus.core.certificate.CertificateHelper.StoreType.PKCS12;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;


/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
public class CertificateHelperTest {

    @Spy
    private CertificateHelper certificateHelper = new CertificateHelper();

    @Test
    public void checkTruststoreTypeValidationHappy1() {
        certificateHelper.validateStoreType(JKS.name(), "test.jks");
    }

    @Test
    public void checkTruststoreTypeValidationHappy2() {
        certificateHelper.validateStoreType(JKS.name(), "test.JKS");
    }

    @Test
    public void checkTruststoreTypeValidationHappy3() {
        certificateHelper.validateStoreType("pkcs12", "test_filename.pfx");
    }

    @Test
    public void checkTruststoreTypeValidationHappy4() {
        certificateHelper.validateStoreType("pkcs12", "test_filename.p12");
    }

    @Test
    public void checkTruststoreTypeValidationNegative1() {
        try {
            certificateHelper.validateStoreType(JKS.name(), "test_filename_wrong_extension.p12");
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCertificateException e) {
            assertTrue(e.getMessage().contains(JKS.name()));
        }
    }

    @Test
    public void checkTruststoreTypeValidationNegative2() {
        try {
            certificateHelper.validateStoreType(JKS.name(), "test_filename_no_extension.txt");
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCertificateException e) {
            assertTrue(e.getMessage().contains("txt"));
        }
    }

    @Test
    public void checkTruststoreTypeValidationNegative3() {
        try {
            certificateHelper.validateStoreType("pkcs12", "test_filename_unknown_extension.txt");
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCertificateException e) {
            assertTrue(e.getMessage().contains("pkcs12"));
        }
    }

    @Test
    public void testValidateStoreFileNameNegative() {
        try {
            certificateHelper.validateStoreFileName("test_filename_unknown_extension.txt");
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCertificateException e) {
            assertTrue(e.getMessage().contains("txt"));
        }
    }

    @Test
    public void testValidateStoreFileNamePositive() {
        try {
            certificateHelper.validateStoreFileName("test_filename.p12");
            certificateHelper.validateStoreFileName("test_filename.jks");
            certificateHelper.validateStoreFileName("test_filename.pfx");
        } catch (DomibusCertificateException e) {
            Assertions.fail("Unexpected exception was raised!");
        }
    }

    @Test
    public void loadTrustStoreFromContent() throws Exception {
        Mockito.doThrow(new IOException()).when(certificateHelper).getNewKeystoreInternally(any(), eq(null), any(), any());
        Mockito.doThrow(new IOException()).when(certificateHelper).getNewKeystoreInternally(any(), eq(BouncyCastleProvider.PROVIDER_NAME), any(), any());

        // When
        CryptoException cryptoException = assertThrows(CryptoException.class, () -> certificateHelper.getNewKeystore(PKCS12.name(), new byte[0], ""));
        assertTrue(cryptoException.getMessage().contains("[DOM_001]:Could not load store having type PKCS12"));
    }
}
