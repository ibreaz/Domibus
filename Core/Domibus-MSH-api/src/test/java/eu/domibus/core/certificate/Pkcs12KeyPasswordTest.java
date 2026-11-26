package eu.domibus.core.certificate;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks which PKCS12/JKS stores with private key passwords different from the store password can be loaded,
 * depending on the position of BouncyCastle in the provider list.
 *
 * @author maierga
 * @since 6.0.0
 */
class Pkcs12KeyPasswordTest {

    private static final String ORIGINAL_STORE = "/gateway_keystore_secProf_difPass.p12";

    private static final String STORE_PASSWORD = "test123";

    private static final Map<String, String> KEY_PASSWORDS = Map.of(
            "blue_gw", "test123",
            "blue_gw_rsa_sign", "test123",
            "blue_gw_rsa_decrypt", "123456");

    private static final String LEGACY_PKCS12_PROPERTY = "keystore.pkcs12.legacy";

    private static final String MODERN_DIFFERENT_PASSWORDS = "modern_diff";
    private static final String MODERN_SAME_PASSWORD = "modern_same";
    private static final String LEGACY_DIFFERENT_PASSWORDS = "legacy_diff";
    private static final String LEGACY_SAME_PASSWORD = "legacy_same";
    private static final String JKS_DIFFERENT_PASSWORDS = "jks_diff";

    private static final Map<String, byte[]> STORES = new HashMap<>();

    private static Provider initialBouncyCastle;

    private static int initialBouncyCastlePosition;

    @BeforeAll
    static void createStoreVariants() throws Exception {
        rememberInitialBouncyCastle();
        removeBouncyCastle();
        KeyStore original = loadWithProvider(readOriginalStore(), "PKCS12", "SUN");

        STORES.put(MODERN_DIFFERENT_PASSWORDS, readOriginalStore());
        STORES.put(MODERN_SAME_PASSWORD, copyStore(original, "PKCS12", false, false));
        STORES.put(LEGACY_DIFFERENT_PASSWORDS, copyStore(original, "PKCS12", true, true));
        STORES.put(LEGACY_SAME_PASSWORD, copyStore(original, "PKCS12", true, false));
        STORES.put(JKS_DIFFERENT_PASSWORDS, copyStore(original, "JKS", false, true));
    }

    @AfterEach
    void cleanProviders() {
        removeBouncyCastle();
    }

    @AfterAll
    static void restoreInitialBouncyCastle() {
        removeBouncyCastle();
        if (initialBouncyCastle != null) {
            Security.insertProviderAt(initialBouncyCastle, initialBouncyCastlePosition);
        }
    }

    @Test
    void bcFirst_defaultPkcs12ProviderIsBc() throws Exception {
        // given
        registerBouncyCastleAt(1);

        // when
        String provider = KeyStore.getInstance("PKCS12").getProvider().getName();

        // then
        assertEquals("BC", provider);
    }

    @Test
    void bcFirst_modernStoreWithDifferentKeyPasswords_failsWithDomibus5214Logic() {
        // given
        registerBouncyCastleAt(1);

        // when
        IOException exception = assertThrows(IOException.class,
                () -> loadLikeDomibus5214(STORES.get(MODERN_DIFFERENT_PASSWORDS), "PKCS12"));

        // then
        assertTrue(exception.getMessage().contains("pad block corrupted"), exception.getMessage());
    }

    @Test
    void bcFirst_legacyStoreWithDifferentKeyPasswords_failsWithDomibus5214Logic() {
        // given
        registerBouncyCastleAt(1);

        // when
        IOException exception = assertThrows(IOException.class,
                () -> loadLikeDomibus5214(STORES.get(LEGACY_DIFFERENT_PASSWORDS), "PKCS12"));

        // then
        assertTrue(exception.getMessage().contains("pad block corrupted"), exception.getMessage());
    }

    /**
     * The reported bug: the store is loaded and each key is opened with its own password.
     */
    @Test
    void bcFirst_modernStoreWithDifferentKeyPasswords_loadsWithCurrentLogic() throws Exception {
        // given
        registerBouncyCastleAt(1);

        // when
        KeyStore keyStore = loadLikeDomibusCurrent(STORES.get(MODERN_DIFFERENT_PASSWORDS), "PKCS12");

        // then
        openEachKeyWithItsPassword(keyStore);
    }

    @ParameterizedTest
    @ValueSource(strings = {MODERN_SAME_PASSWORD, LEGACY_SAME_PASSWORD})
    void bcFirst_pkcs12WithSamePassword_loadsWithBc(String storeName) throws Exception {
        // given
        registerBouncyCastleAt(1);

        // when
        KeyStore keyStore = loadLikeDomibus5214(STORES.get(storeName), "PKCS12");

        // then
        assertEquals("BC", keyStore.getProvider().getName());
        assertEquals(3, countKeysOpenedWithStorePassword(keyStore));
    }

    @Test
    void bcFirst_jksWithDifferentKeyPasswords_loadsAndOpensEachKeyWithItsPassword() throws Exception {
        // given
        registerBouncyCastleAt(1);

        // when
        KeyStore keyStore = loadLikeDomibus5214(STORES.get(JKS_DIFFERENT_PASSWORDS), "JKS");

        // then
        assertEquals(3, countKeysOpenedWithTheirPasswords(keyStore));
    }

    @ParameterizedTest
    @ValueSource(strings = {MODERN_DIFFERENT_PASSWORDS, LEGACY_DIFFERENT_PASSWORDS})
    void bcAfterSunJce_pkcs12WithDifferentKeyPasswords_loadsWithSunAndOpensEachKey(String storeName) throws Exception {
        // given
        registerBouncyCastleAt(positionOf("SunJCE") + 1);

        // when
        KeyStore keyStore = loadLikeDomibus5214(STORES.get(storeName), "PKCS12");

        // then
        assertEquals("SUN", keyStore.getProvider().getName());
        assertEquals(3, countKeysOpenedWithTheirPasswords(keyStore));
    }

    @ParameterizedTest
    @ValueSource(strings = {MODERN_SAME_PASSWORD, LEGACY_SAME_PASSWORD})
    void bcAfterSunJce_pkcs12WithSamePassword_stillLoads(String storeName) throws Exception {
        // given
        registerBouncyCastleAt(positionOf("SunJCE") + 1);

        // when
        KeyStore keyStore = loadLikeDomibus5214(STORES.get(storeName), "PKCS12");

        // then
        assertEquals(3, countKeysOpenedWithStorePassword(keyStore));
    }

    @Test
    void bcAfterSunAndBeforeSunJce_legacyStoreWithDifferentKeyPasswords_loads() throws Exception {
        // given
        registerBouncyCastleAt(positionOf("SunJCE"));

        // when
        KeyStore keyStore = loadLikeDomibus5214(STORES.get(LEGACY_DIFFERENT_PASSWORDS), "PKCS12");

        // then
        assertEquals("SUN", keyStore.getProvider().getName());
        assertEquals(3, countKeysOpenedWithTheirPasswords(keyStore));
    }

    @Test
    void bcAfterSunAndBeforeSunJce_modernStoreWithDifferentKeyPasswords_fails() {
        // given
        registerBouncyCastleAt(positionOf("SunJCE"));

        // when
        IOException exception = assertThrows(IOException.class,
                () -> loadLikeDomibus5214(STORES.get(MODERN_DIFFERENT_PASSWORDS), "PKCS12"));

        // then
        assertTrue(exception.getMessage().contains("keystore password was incorrect"), exception.getMessage());
    }

    @Test
    void bcBeforeSunJce_pbeSecretKeyFactoryIsBcAndEncodesPasswordAsPkcs12() throws Exception {
        // given
        registerBouncyCastleAt(1);

        // when
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBE");
        byte[] encodedPassword = encodePassword(factory);

        // then
        assertEquals("BC", factory.getProvider().getName());
        assertEquals(pkcs12PasswordLength(STORE_PASSWORD), encodedPassword.length);
    }

    @Test
    void bcAfterSunJce_pbeSecretKeyFactoryIsSunJceAndKeepsRawPassword() throws Exception {
        // given
        registerBouncyCastleAt(positionOf("SunJCE") + 1);

        // when
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBE");
        byte[] encodedPassword = encodePassword(factory);

        // then
        assertEquals("SunJCE", factory.getProvider().getName());
        assertEquals(STORE_PASSWORD.length(), encodedPassword.length);
    }

    @Test
    void bcFirstWithoutPbeAlias_modernStoreWithDifferentKeyPasswords_loadsWithSun() throws Exception {
        // given
        registerBouncyCastleWithoutPbeAliasAt(1);

        // when
        KeyStore keyStore = loadWithProvider(STORES.get(MODERN_DIFFERENT_PASSWORDS), "PKCS12", "SUN");

        // then
        assertEquals(3, countKeysOpenedWithTheirPasswords(keyStore));
    }

    @Test
    void bcFirstWithoutPbeAlias_legacyStore_loadsWithSunButKeysCannotBeOpened() throws Exception {
        // given
        registerBouncyCastleWithoutPbeAliasAt(1);

        // when
        KeyStore keyStore = loadWithProvider(STORES.get(LEGACY_SAME_PASSWORD), "PKCS12", "SUN");

        // then
        assertEquals(0, countKeysOpenedWithStorePassword(keyStore));
    }

    /**
     * Same steps as KeyStoreContentInfo.loadKeyStore in Domibus 5.2.1.4: default provider, store password.
     */
    private static KeyStore loadLikeDomibus5214(byte[] content, String type) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(type);
        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore.load(stream, STORE_PASSWORD.toCharArray());
        }
        return keyStore;
    }

    /**
     * Loads the store with CertificateHelper, which tries the configured private key passwords
     * when neither the default provider nor BouncyCastle can load the store.
     */
    private static KeyStore loadLikeDomibusCurrent(byte[] content, String type) {
        return new CertificateHelper().getNewKeystore(type, content, STORE_PASSWORD, () -> List.copyOf(KEY_PASSWORDS.values()));
    }

    private static KeyStore loadWithProvider(byte[] content, String type, String provider) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(type, provider);
        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore.load(stream, STORE_PASSWORD.toCharArray());
        }
        return keyStore;
    }

    /**
     * Copies all key entries to a new store, keeping each key password or using the store password for all.
     */
    private static byte[] copyStore(KeyStore source, String type, boolean legacyFormat, boolean keepKeyPasswords) throws Exception {
        if (legacyFormat) {
            System.setProperty(LEGACY_PKCS12_PROPERTY, "true");
        }
        try {
            KeyStore target = KeyStore.getInstance(type, "SUN");
            target.load(null, null);
            for (String alias : Collections.list(source.aliases())) {
                Key key = source.getKey(alias, KEY_PASSWORDS.get(alias).toCharArray());
                char[] targetPassword = targetKeyPassword(alias, keepKeyPasswords).toCharArray();
                target.setKeyEntry(alias, key, targetPassword, source.getCertificateChain(alias));
            }
            return storeToBytes(target);
        } finally {
            System.clearProperty(LEGACY_PKCS12_PROPERTY);
        }
    }

    private static String targetKeyPassword(String alias, boolean keepKeyPasswords) {
        if (keepKeyPasswords) {
            return KEY_PASSWORDS.get(alias);
        }
        return STORE_PASSWORD;
    }

    private static byte[] storeToBytes(KeyStore keyStore) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            keyStore.store(out, STORE_PASSWORD.toCharArray());
            return out.toByteArray();
        }
    }

    private static byte[] readOriginalStore() throws IOException {
        try (InputStream stream = Pkcs12KeyPasswordTest.class.getResourceAsStream(ORIGINAL_STORE)) {
            return stream.readAllBytes();
        }
    }

    private static int countKeysOpenedWithTheirPasswords(KeyStore keyStore) throws Exception {
        int opened = 0;
        for (String alias : Collections.list(keyStore.aliases())) {
            if (canOpenKey(keyStore, alias, KEY_PASSWORDS.get(alias))) {
                opened++;
            }
        }
        return opened;
    }

    private static void openEachKeyWithItsPassword(KeyStore keyStore) throws Exception {
        for (String alias : Collections.list(keyStore.aliases())) {
            Key key = keyStore.getKey(alias, KEY_PASSWORDS.get(alias).toCharArray());
            assertNotNull(key, "No private key for alias " + alias);
        }
    }

    private static int countKeysOpenedWithStorePassword(KeyStore keyStore) throws Exception {
        int opened = 0;
        for (String alias : Collections.list(keyStore.aliases())) {
            if (canOpenKey(keyStore, alias, STORE_PASSWORD)) {
                opened++;
            }
        }
        return opened;
    }

    private static boolean canOpenKey(KeyStore keyStore, String alias, String password) {
        try {
            return keyStore.getKey(alias, password.toCharArray()) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] encodePassword(SecretKeyFactory factory) throws Exception {
        return factory.generateSecret(new PBEKeySpec(STORE_PASSWORD.toCharArray())).getEncoded();
    }

    /**
     * PKCS12 password encoding: UTF-16BE (BMPString) with a 2-byte null terminator.
     */
    private static int pkcs12PasswordLength(String password) {
        return (password.length() + 1) * 2;
    }

    /**
     * 1-based position of the provider, as used by Security.insertProviderAt.
     */
    private static int positionOf(String providerName) {
        List<Provider> providers = List.of(Security.getProviders());
        for (int i = 0; i < providers.size(); i++) {
            if (providers.get(i).getName().equals(providerName)) {
                return i + 1;
            }
        }
        throw new IllegalStateException("Provider not registered: " + providerName);
    }

    /**
     * Same as BouncyCastleInitializer.registerBouncyCastle in Domibus.
     */
    private static void registerBouncyCastleAt(int position) {
        removeBouncyCastle();
        Security.insertProviderAt(new BouncyCastleProvider(), position);
    }

    private static void registerBouncyCastleWithoutPbeAliasAt(int position) {
        removeBouncyCastle();
        BouncyCastleProvider provider = new BouncyCastleProvider();
        provider.remove("Alg.Alias.SecretKeyFactory.PBE");
        Security.insertProviderAt(provider, position);
    }

    /**
     * Keeps the BouncyCastle provider registered before this test, if any, so it can be put back at the same position.
     */
    private static void rememberInitialBouncyCastle() {
        initialBouncyCastle = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME);
        if (initialBouncyCastle != null) {
            initialBouncyCastlePosition = positionOf(BouncyCastleProvider.PROVIDER_NAME);
        }
    }

    private static void removeBouncyCastle() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
    }
}
