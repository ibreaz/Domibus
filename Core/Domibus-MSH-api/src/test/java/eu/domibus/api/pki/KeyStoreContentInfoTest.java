package eu.domibus.api.pki;

import eu.domibus.api.crypto.CryptoException;
import org.apache.commons.io.IOUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    public void testLoadKeyStore_RealP12FileFromClasspath() throws Exception {
        byte[] content;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            assertNotNull(is, "testkeystore.p12 should exist on test classpath");
            content = IOUtils.toByteArray(is);
        }

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("testkeystore.p12");
        contentInfo.setType("PKCS12");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(content);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals("PKCS12", loadedStore.getType());
        assertTrue(loadedStore.containsAlias("cn_available"));
        assertTrue(loadedStore.containsAlias("cn_not_available"));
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
        contentInfo.setType("JKS");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(content);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals("JKS", loadedStore.getType());
        assertTrue(loadedStore.containsAlias("blue_gw"));
        assertTrue(loadedStore.containsAlias("red_gw"));
    }

    @Test
    public void testLoadKeyStore_RealP12CreatedWithSunProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance("PKCS12");
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a PKCS12 store explicitly using SUN provider
        KeyStore sunStore = KeyStore.getInstance("PKCS12", "SUN");
        sunStore.load(null, STORE_PASSWORD.toCharArray());
        sunStore.setCertificateEntry("sun_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        sunStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("sun-store.p12");
        contentInfo.setType("PKCS12");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        // loadKeyStore tries BC first; if BC fails on SUN-encoded PBES2, it falls back to SUN and succeeds
        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals("PKCS12", loadedStore.getType());
        assertTrue(loadedStore.containsAlias("sun_cert"));
    }

    @Test
    public void testLoadKeyStore_RealP12CreatedWithBouncyCastleProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance("PKCS12");
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a PKCS12 store explicitly using BouncyCastle provider
        KeyStore bcStore = KeyStore.getInstance("PKCS12", "BC");
        bcStore.load(null, STORE_PASSWORD.toCharArray());
        bcStore.setCertificateEntry("bc_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bcStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("bc-store.p12");
        contentInfo.setType("PKCS12");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        // loadKeyStore tries BC first and succeeds directly
        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals("PKCS12", loadedStore.getType());
        assertTrue(loadedStore.containsAlias("bc_cert"));
    }

    @Test
    public void testLoadKeyStore_RealJksCreatedWithSunProvider() throws Exception {
        // Load an existing certificate from testkeystore.p12
        Certificate certificate;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("testkeystore.p12")) {
            KeyStore refStore = KeyStore.getInstance("PKCS12");
            refStore.load(is, STORE_PASSWORD.toCharArray());
            certificate = refStore.getCertificate("cn_available");
        }
        assertNotNull(certificate);

        // Create a JKS store explicitly using SUN provider
        KeyStore jksStore = KeyStore.getInstance("JKS", "SUN");
        jksStore.load(null, STORE_PASSWORD.toCharArray());
        jksStore.setCertificateEntry("jks_cert", certificate);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        jksStore.store(bos, STORE_PASSWORD.toCharArray());
        byte[] storeBytes = bos.toByteArray();

        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("test-jks-store.jks");
        contentInfo.setType("JKS");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent(storeBytes);

        KeyStore loadedStore = contentInfo.loadKeyStore();
        assertNotNull(loadedStore);
        assertEquals("JKS", loadedStore.getType());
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
        contentInfo.setType("PKCS12");
        contentInfo.setPassword("wrong_password");
        contentInfo.setContent(content);

        CryptoException exception = assertThrows(CryptoException.class, () -> contentInfo.loadKeyStore());
        assertTrue(exception.getMessage().contains("Could not load store named testkeystore.p12"));
    }

    @Test
    public void testLoadKeyStore_CorruptedContentThrowsCryptoException() {
        KeyStoreContentInfo contentInfo = new KeyStoreContentInfo();
        contentInfo.setName("corrupted.p12");
        contentInfo.setType("PKCS12");
        contentInfo.setPassword(STORE_PASSWORD);
        contentInfo.setContent("corrupted_content_that_cannot_be_parsed".getBytes());

        CryptoException exception = assertThrows(CryptoException.class, () -> contentInfo.loadKeyStore());
        assertTrue(exception.getMessage().contains("Could not load store named corrupted.p12"));
    }
}
