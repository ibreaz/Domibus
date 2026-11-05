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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;

import static eu.domibus.core.certificate.CertificateHelper.StoreType.JKS;
import static eu.domibus.core.certificate.CertificateHelper.StoreType.PKCS12;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    /** Checks both explicit overloads use BC without changing global provider registration. */
    @Test
    public void explicitProviderCreatesAndLoadsPkcs12WithoutChangingProviderOrder() throws Exception {
        Provider[] originalProviders = Security.getProviders();
        Provider provider = new BouncyCastleProvider();
        KeyStore empty = certificateHelper.getNewKeystore(PKCS12.name(), provider);
        assertSame(provider, empty.getProvider());
        assertEquals(0, empty.size());

        String password = "provider-test";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        empty.store(output, password.toCharArray());
        byte[] content = output.toByteArray();
        KeyStore loaded = certificateHelper.getNewKeystore(PKCS12.name(), content, password, provider);

        assertSame(provider, loaded.getProvider());
        assertEquals(0, loaded.size());
        assertArrayEquals(originalProviders, Security.getProviders());
    }

    /** Checks BC's unsupported JKS type retains ordinary JCA selection for creation and loading. */
    @Test
    public void explicitProviderRetainsDefaultSelectionForUnsupportedStoreType() throws Exception {
        Provider provider = new BouncyCastleProvider();
        Provider expected = KeyStore.getInstance(JKS.name()).getProvider();
        KeyStore empty = certificateHelper.getNewKeystore(JKS.name(), provider);
        assertSame(expected, empty.getProvider());

        String password = "provider-test";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        empty.store(output, password.toCharArray());
        byte[] content = output.toByteArray();
        KeyStore loaded = certificateHelper.getNewKeystore(JKS.name(), content, password, provider);

        assertSame(expected, loaded.getProvider());
        assertEquals(0, loaded.size());
    }

    /** Checks a SUN-readable store that BC rejects fails without retrying SUN in explicit mode. */
    @Test
    public void explicitProviderDoesNotRetryAfterLoadFailure() throws Exception {
        byte[] content;
        try (InputStream input = getClass().getResourceAsStream("/testkeystore.p12")) {
            assertNotNull(input);
            content = input.readAllBytes();
        }
        KeyStore sunStore = KeyStore.getInstance(PKCS12.name(), "SUN");
        try (InputStream input = new java.io.ByteArrayInputStream(content)) {
            sunStore.load(input, "test123".toCharArray());
        }
        assertTrue(sunStore.containsAlias("cn_available"));

        Provider provider = new BouncyCastleProvider();
        CryptoException failure = assertThrows(CryptoException.class,
                () -> certificateHelper.getNewKeystore(PKCS12.name(), content, "test123", provider));
        assertTrue(failure.getCause() instanceof IOException);
    }
}
