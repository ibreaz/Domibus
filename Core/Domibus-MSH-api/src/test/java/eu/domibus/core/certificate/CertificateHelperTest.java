package eu.domibus.core.certificate;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.PrivateKeyPasswordProvider;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;


/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
public class CertificateHelperTest {

    private static final String STORE_WITH_DIFFERENT_KEY_PASSWORDS = "/gateway_keystore_secProf_difPass.p12";

    private static final String STORE_PASSWORD = "test123";

    private static final String DECRYPT_KEY_PASSWORD = "123456";

    @Spy
    private CertificateHelper certificateHelper = new CertificateHelper();

    @Mock
    private PrivateKeyPasswordProvider privateKeyPasswordProvider;

    @BeforeAll
    public static void registerBouncyCastle() {
        Security.addProvider(new BouncyCastleProvider());
    }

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
        CryptoException cryptoException = assertThrows(CryptoException.class, () -> certificateHelper.getNewKeystore(PKCS12.name(), new byte[0], "", Collections::emptyList));
        assertTrue(cryptoException.getMessage().contains("[DOM_001]:Could not load store having type PKCS12"));
    }

    @Test
    public void getNewKeystore_pkcs12WithDifferentKeyPasswords_loadsWithTheConfiguredKeyPasswords() throws Exception {
        // given
        failLoadingWithTheDefaultProvider();
        when(privateKeyPasswordProvider.getPrivateKeyPasswords()).thenReturn(List.of("wrongKeyPassword", DECRYPT_KEY_PASSWORD));

        // when
        KeyStore keyStore = certificateHelper.getNewKeystore(PKCS12.name(), readStore(STORE_WITH_DIFFERENT_KEY_PASSWORDS), STORE_PASSWORD, privateKeyPasswordProvider);

        // then
        assertEquals(BouncyCastleProvider.PROVIDER_NAME, keyStore.getProvider().getName());
        assertEquals(Set.of("blue_gw", "blue_gw_rsa_sign", "blue_gw_rsa_decrypt"), new HashSet<>(Collections.list(keyStore.aliases())));
        assertNotNull(keyStore.getKey("blue_gw_rsa_decrypt", DECRYPT_KEY_PASSWORD.toCharArray()));
        assertNotNull(keyStore.getKey("blue_gw_rsa_sign", STORE_PASSWORD.toCharArray()));
    }

    @Test
    public void getNewKeystore_pkcs12LoadedWithoutTheKeyPasswords_doesNotGetTheKeyPasswords() throws Exception {
        // when
        KeyStore keyStore = certificateHelper.getNewKeystore(PKCS12.name(), readStore("/testkeystore.p12"), STORE_PASSWORD, privateKeyPasswordProvider);

        // then
        assertTrue(keyStore.containsAlias("cn_available"));
        verifyNoInteractions(privateKeyPasswordProvider);
    }

    @Test
    public void getNewKeystore_pkcs12KeyPasswordNotConfigured_failsNamingTheKey() throws Exception {
        // given
        failLoadingWithTheDefaultProvider();
        when(privateKeyPasswordProvider.getPrivateKeyPasswords()).thenReturn(List.of("wrongKeyPassword"));
        byte[] content = readStore(STORE_WITH_DIFFERENT_KEY_PASSWORDS);

        // when
        CryptoException cryptoException = assertThrows(CryptoException.class,
                () -> certificateHelper.getNewKeystore(PKCS12.name(), content, STORE_PASSWORD, privateKeyPasswordProvider));

        // then
        assertTrue(cryptoException.getMessage().contains("[blue_gw_rsa_decrypt]"), cryptoException.getMessage());
    }

    @Test
    public void getNewKeystore_pkcs12WithoutKeyPasswords_throwsTheLoadingError() throws Exception {
        // given
        failLoadingWithTheDefaultProvider();
        when(privateKeyPasswordProvider.getPrivateKeyPasswords()).thenReturn(Collections.emptyList());
        byte[] content = readStore(STORE_WITH_DIFFERENT_KEY_PASSWORDS);

        // when
        CryptoException cryptoException = assertThrows(CryptoException.class,
                () -> certificateHelper.getNewKeystore(PKCS12.name(), content, STORE_PASSWORD, privateKeyPasswordProvider));

        // then
        assertTrue(cryptoException.getMessage().contains("[DOM_001]:Could not load store having type PKCS12"), cryptoException.getMessage());
    }

    @Test
    public void restorePrivateKeyPasswords_jksStore_returnsTheContentWithoutReadingThePreviousOne() {
        // given
        byte[] content = {1, 2, 3};

        // when
        byte[] result = certificateHelper.restorePrivateKeyPasswords(JKS.name(), content,
                () -> Assertions.fail("The previous content must not be read"), STORE_PASSWORD, privateKeyPasswordProvider);

        // then
        Assertions.assertSame(content, result);
        verifyNoInteractions(privateKeyPasswordProvider);
    }

    @Test
    public void restorePrivateKeyPasswords_invalidPreviousContent_returnsTheContent() {
        // given
        when(privateKeyPasswordProvider.getPrivateKeyPasswords()).thenReturn(List.of("123456"));
        byte[] content = {1, 2, 3};

        // when
        byte[] result = certificateHelper.restorePrivateKeyPasswords(PKCS12.name(), content, () -> new byte[]{4, 5, 6}, STORE_PASSWORD, privateKeyPasswordProvider);

        // then
        Assertions.assertSame(content, result);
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

    /**
     * Same as on Tomcat, where the default PKCS12 provider is BouncyCastle.
     */
    private void failLoadingWithTheDefaultProvider() throws Exception {
        Mockito.doThrow(new IOException("default provider failure")).when(certificateHelper).getNewKeystoreInternally(any(), eq(null), any(), any());
    }

    private byte[] readStore(String resource) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            return stream.readAllBytes();
        }
    }
}
