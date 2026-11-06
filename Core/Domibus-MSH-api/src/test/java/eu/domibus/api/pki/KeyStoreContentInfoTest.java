package eu.domibus.api.pki;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.core.certificate.CertificateHelper;
import org.apache.commons.io.IOUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;

import static eu.domibus.core.certificate.CertificateHelper.StoreType.JKS;
import static eu.domibus.core.certificate.CertificateHelper.StoreType.PKCS12;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class KeyStoreContentInfoTest {

    private static final String STORE_PASSWORD = "test123";

    @BeforeAll
    public static void initSecurity() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @Test
    public void testLoadKeyStore_OracleSunP12_FailsOnBCAndFallsBackToSun() throws Exception {
        byte[] content;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            assertNotNull(is, "testkeystore.p12 (Oracle SUN PKCS#12 store) should exist on test classpath");
            content = IOUtils.toByteArray(is);
        }

        // 1. Verify that Bouncy Castle directly fails to load this Oracle SUN PKCS#12 store due to PBES2 padding mismatch
        KeyStore bcStore = KeyStore.getInstance(PKCS12.name(), "BC");
        IOException bcException = assertThrows(IOException.class, () -> {
            try (InputStream is = new ByteArrayInputStream(content)) {
                bcStore.load(is, STORE_PASSWORD.toCharArray());
            }
        });
        assertTrue(bcException.getMessage().contains("pad block corrupted"),
                "BouncyCastle must fail with 'pad block corrupted' on Oracle SUN PKCS#12 store");

        // 2. Verify that the default SUN provider can load this Oracle SUN store directly
        KeyStore sunStore = KeyStore.getInstance(PKCS12.name(), "SUN");
        try (InputStream is = new ByteArrayInputStream(content)) {
            sunStore.load(is, STORE_PASSWORD.toCharArray());
        }
        assertTrue(sunStore.containsAlias("cn_available"));

        // 3. Verify that KeyStoreContentInfo.loadKeyStore() catches the BC failure,
        // falls back to the default SUN provider, and loads the store cleanly
        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("testkeystore.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(content);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(PKCS12.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("cn_available"));
        assertTrue(loadedStore.containsAlias("cn_not_available"));
    }

    @Test
    public void testLoadKeyStore_RealP12WithEdDSAFrom15953() throws Exception {
        byte[] content;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("gateway_keystore_EDELIVERY-15953.p12")) {
            assertNotNull(is, "gateway_keystore_EDELIVERY-15953.p12 should exist on test classpath");
            content = IOUtils.toByteArray(is);
        }

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("gateway_keystore_EDELIVERY-15953.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword("security");
        contentInfo.setContent(content);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(PKCS12.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("iep_domibus_red_ap_eddsa_sign"));
        assertTrue(loadedStore.containsAlias("iep_domibus_red_ap_eddsa_decrypt"));
        assertTrue(loadedStore.containsAlias("iep_domibus_green_ap_ecdsa_sign"));
    }

    @Test
    public void testLoadKeyStore_RealJksFileFromClasspath() throws Exception {
        byte[] content;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.jks")) {
            assertNotNull(is, "testkeystore.jks should exist on test classpath");
            content = IOUtils.toByteArray(is);
        }

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("testkeystore.jks");
        contentInfo.setType(JKS.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(content);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(JKS.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("blue_gw"));
        assertTrue(loadedStore.containsAlias("red_gw"));
    }

    @Test
    public void testLoadKeyStore_RealP12CreatedWithSunProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance(PKCS12.name());
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a PKCS12 store explicitly using SUN provider
        KeyStore sunStore = KeyStore.getInstance(PKCS12.name(), "SUN");
        sunStore.load(null, STORE_PASSWORD.toCharArray());
        sunStore.setCertificateEntry("sun_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        sunStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("sun-store.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        // loadKeyStore tries BC first; if BC fails on SUN-encoded PBES2, it falls back to SUN and succeeds
        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(PKCS12.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("sun_cert"));
    }

    @Test
    public void testLoadKeyStore_RealP12CreatedWithBouncyCastleProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance(PKCS12.name());
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a PKCS12 store explicitly using BouncyCastle provider
        KeyStore bcStore = KeyStore.getInstance(PKCS12.name(), "BC");
        bcStore.load(null, STORE_PASSWORD.toCharArray());
        bcStore.setCertificateEntry("bc_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bcStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("bc-store.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        // loadKeyStore tries BC first and succeeds directly
        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(PKCS12.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("bc_cert"));
    }

    @Test
    public void testLoadKeyStore_RealJksCreatedWithSunProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance(PKCS12.name());
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a JKS store explicitly using SUN provider
        KeyStore jksStore = KeyStore.getInstance(JKS.name(), "SUN");
        jksStore.load(null, STORE_PASSWORD.toCharArray());
        jksStore.setCertificateEntry("jks_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        jksStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("test-jks-store.jks");
        contentInfo.setType(JKS.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals(JKS.name(), loadedStore.getType());
        assertTrue(loadedStore.containsAlias("jks_cert"));
    }

    @Test
    public void testLoadKeyStore_RealStore_WrongPasswordThrowsCryptoException() throws Exception {
        byte[] content;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            content = IOUtils.toByteArray(is);
        }

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("testkeystore.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword("wrong_password");
        contentInfo.setContent(content);

        CryptoException exception = assertThrows(CryptoException.class, () -> contentInfo.loadKeyStore());
        assertTrue(exception.getMessage().contains("Could not load store having type PKCS12"));
    }

    @Test
    public void testLoadKeyStore_CorruptedContentThrowsCryptoException() {
        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("corrupted.p12");
        contentInfo.setType(PKCS12.name());
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent("corrupted_content_that_cannot_be_parsed".getBytes());

        CryptoException exception = assertThrows(CryptoException.class, () -> contentInfo.loadKeyStore());
        assertTrue(exception.getMessage().contains("Could not load store having type PKCS12"));
    }

    /** Checks the provider overload dispatches to the HSM implementation without accessing its content. */
    @Test
    public void explicitProviderKeepsExistingHsmStore() {
        KeyStore keyStore = mock(KeyStore.class);
        HsmKeyStoreContentInfo hsmStoreInfo = new HsmKeyStoreContentInfo();
        hsmStoreInfo.setKeyStore(keyStore);
        KeyStoreContentInfo storeInfo = hsmStoreInfo;

        KeyStore loaded = storeInfo.loadKeyStore(new BouncyCastleProvider());

        assertSame(keyStore, loaded);
    }
}
