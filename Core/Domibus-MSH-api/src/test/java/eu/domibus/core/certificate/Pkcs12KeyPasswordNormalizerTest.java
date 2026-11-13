package eu.domibus.core.certificate;

import org.bouncycastle.asn1.DERBMPString;
import org.bouncycastle.asn1.oiw.OIWObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS12PfxPduBuilder;
import org.bouncycastle.pkcs.PKCS12SafeBag;
import org.bouncycastle.pkcs.PKCS12SafeBagBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS12SafeBagBuilder;
import org.bouncycastle.pkcs.jcajce.JcePKCS12MacCalculatorBuilder;
import org.bouncycastle.pkcs.jcajce.JcePKCSPBEOutputEncryptorBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author maierga
 * @since 6.0.0
 */
class Pkcs12KeyPasswordNormalizerTest {

    private static final String STORE_WITH_DIFFERENT_KEY_PASSWORDS = "/gateway_keystore_secProf_difPass.p12";

    private static final String STORE_PASSWORD = "test123";

    private static final String DECRYPT_KEY_PASSWORD = "123456";

    private static final String EC_ALIAS = "ec_decrypt";

    private static final Map<String, String> KEY_PASSWORDS = Map.of(
            "blue_gw", STORE_PASSWORD,
            "blue_gw_rsa_sign", STORE_PASSWORD,
            "blue_gw_rsa_decrypt", DECRYPT_KEY_PASSWORD);

    private static final Provider BOUNCY_CASTLE = new BouncyCastleProvider();

    private static byte[] modernStore;

    private static byte[] legacyStore;

    private final Pkcs12KeyPasswordNormalizer normalizer = new Pkcs12KeyPasswordNormalizer();

    @BeforeAll
    static void readStores() throws Exception {
        try (InputStream stream = Pkcs12KeyPasswordNormalizerTest.class.getResourceAsStream(STORE_WITH_DIFFERENT_KEY_PASSWORDS)) {
            modernStore = stream.readAllBytes();
        }
        byte[] normalizedModernStore = new Pkcs12KeyPasswordNormalizer()
                .normalize(modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD))
                .orElseThrow();
        legacyStore = createLegacyStoreWithDifferentKeyPasswords(loadWithBouncyCastle(normalizedModernStore));
    }

    @Test
    void normalize_modernStoreWithDifferentKeyPasswords_reEncryptsTheKeysWithTheStorePassword() throws Exception {
        // given
        assertThrows(IOException.class, () -> loadWithBouncyCastle(modernStore));

        // when
        Optional<byte[]> normalizedStore = normalizer.normalize(modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertEachKeyMatchesItsCertificate(loadWithBouncyCastle(normalizedStore.orElseThrow()));
    }

    @Test
    void normalize_legacyStoreWithDifferentKeyPasswords_reEncryptsTheKeysWithTheStorePassword() throws Exception {
        // given
        assertThrows(IOException.class, () -> loadWithBouncyCastle(legacyStore));

        // when
        Optional<byte[]> normalizedStore = normalizer.normalize(legacyStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertEachKeyMatchesItsCertificate(loadWithBouncyCastle(normalizedStore.orElseThrow()));
    }

    @Test
    void normalize_storeWithKeysUsingTheStorePassword_returnsEmpty() throws Exception {
        // given
        byte[] storeWithSamePassword = normalizer.normalize(modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD)).orElseThrow();

        // when
        Optional<byte[]> normalizedStore = normalizer.normalize(storeWithSamePassword, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertTrue(normalizedStore.isEmpty());
    }

    @Test
    void normalize_wrongStorePassword_returnsEmpty() throws Exception {
        // when
        Optional<byte[]> normalizedStore = normalizer.normalize(modernStore, "wrongStorePassword", List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertTrue(normalizedStore.isEmpty());
    }

    @Test
    void normalize_keyPasswordNotConfigured_failsNamingTheKey() {
        // when
        UnrecoverableKeyException exception = assertThrows(UnrecoverableKeyException.class,
                () -> normalizer.normalize(modernStore, STORE_PASSWORD, List.of("wrongKeyPassword")));

        // then
        assertTrue(exception.getMessage().contains("[blue_gw_rsa_decrypt]"), exception.getMessage());
    }

    @Test
    void restoreOwnPasswords_storeWrittenByBouncyCastle_encryptsAgainTheKeyHavingItsOwnPassword() throws Exception {
        // given
        byte[] writtenByBouncyCastle = storeWithBouncyCastle(loadNormalizedModernStore());

        // when
        Optional<byte[]> restoredStore = normalizer.restoreOwnPasswords(writtenByBouncyCastle, modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        KeyStore keyStore = loadWithSun(restoredStore.orElseThrow());
        assertEquals(new TreeSet<>(KEY_PASSWORDS.keySet()), aliases(keyStore));
        for (Map.Entry<String, String> keyPassword : KEY_PASSWORDS.entrySet()) {
            assertNotNull(keyStore.getKey(keyPassword.getKey(), keyPassword.getValue().toCharArray()), keyPassword.getKey());
        }
        assertThrows(UnrecoverableKeyException.class, () -> keyStore.getKey("blue_gw_rsa_decrypt", STORE_PASSWORD.toCharArray()));
    }

    @Test
    void restoreOwnPasswords_keyReplacedUnderTheSameAlias_returnsEmpty() throws Exception {
        // given
        KeyStore keyStore = loadNormalizedModernStore();
        keyStore.setKeyEntry("blue_gw_rsa_decrypt", keyStore.getKey("blue_gw", STORE_PASSWORD.toCharArray()), STORE_PASSWORD.toCharArray(),
                keyStore.getCertificateChain("blue_gw"));
        byte[] writtenByBouncyCastle = storeWithBouncyCastle(keyStore);

        // when
        Optional<byte[]> restoredStore = normalizer.restoreOwnPasswords(writtenByBouncyCastle, modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertTrue(restoredStore.isEmpty());
    }

    @Test
    void restoreOwnPasswords_previousStoreWithKeysUsingTheStorePassword_returnsEmpty() throws Exception {
        // given
        byte[] previousStore = normalizer.normalize(modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD)).orElseThrow();
        byte[] writtenByBouncyCastle = storeWithBouncyCastle(loadWithBouncyCastle(previousStore));

        // when
        Optional<byte[]> restoredStore = normalizer.restoreOwnPasswords(writtenByBouncyCastle, previousStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        assertTrue(restoredStore.isEmpty());
    }

    @Test
    void restoreOwnPasswords_ecKeyWrittenBySun_encryptsAgainTheKeyHavingItsOwnPassword() throws Exception {
        // given
        byte[] previousStore = createSunStoreWithEcKeyHavingItsOwnPassword();
        byte[] normalizedStore = normalizer.normalize(previousStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD)).orElseThrow();
        byte[] writtenByBouncyCastle = storeWithBouncyCastle(loadWithBouncyCastle(normalizedStore));

        // when
        Optional<byte[]> restoredStore = normalizer.restoreOwnPasswords(writtenByBouncyCastle, previousStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD));

        // then
        KeyStore keyStore = loadWithSun(restoredStore.orElseThrow());
        assertNotNull(keyStore.getKey(EC_ALIAS, DECRYPT_KEY_PASSWORD.toCharArray()));
    }

    /**
     * Same as a store created with keytool: an EC key having its own password, written by SUN.
     */
    private static byte[] createSunStoreWithEcKeyHavingItsOwnPassword() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", "SunEC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = generator.generateKeyPair();
        KeyStore keyStore = KeyStore.getInstance("PKCS12", "SUN");
        keyStore.load(null, STORE_PASSWORD.toCharArray());
        keyStore.setKeyEntry(EC_ALIAS, keyPair.getPrivate(), DECRYPT_KEY_PASSWORD.toCharArray(), new Certificate[]{createSelfSignedCertificate(keyPair)});
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        keyStore.store(stream, STORE_PASSWORD.toCharArray());
        return stream.toByteArray();
    }

    private static X509Certificate createSelfSignedCertificate(KeyPair keyPair) throws Exception {
        X500Name name = new X500Name("CN=" + EC_ALIAS);
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date.from(now), Date.from(now.plus(Duration.ofDays(1))),
                name, keyPair.getPublic());
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withECDSA").setProvider(BOUNCY_CASTLE).build(keyPair.getPrivate());
        return new JcaX509CertificateConverter().setProvider(BOUNCY_CASTLE).getCertificate(builder.build(signer));
    }

    private KeyStore loadNormalizedModernStore() throws Exception {
        return loadWithBouncyCastle(normalizer.normalize(modernStore, STORE_PASSWORD, List.of(DECRYPT_KEY_PASSWORD)).orElseThrow());
    }

    /**
     * BouncyCastle writes all the private keys with the store password.
     */
    private static byte[] storeWithBouncyCastle(KeyStore keyStore) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        keyStore.store(stream, STORE_PASSWORD.toCharArray());
        return stream.toByteArray();
    }

    /**
     * SUN checks the password of each private key, like keytool does.
     */
    private static KeyStore loadWithSun(byte[] content) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12", "SUN");
        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore.load(stream, STORE_PASSWORD.toCharArray());
        }
        return keyStore;
    }

    private static void assertEachKeyMatchesItsCertificate(KeyStore keyStore) throws Exception {
        assertEquals(new TreeSet<>(KEY_PASSWORDS.keySet()), aliases(keyStore));
        for (String alias : KEY_PASSWORDS.keySet()) {
            RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) keyStore.getKey(alias, STORE_PASSWORD.toCharArray());
            RSAPublicKey publicKey = (RSAPublicKey) keyStore.getCertificate(alias).getPublicKey();
            assertEquals(publicKey.getModulus(), privateKey.getModulus(), "The private key does not match the certificate of " + alias);
        }
    }

    private static Set<String> aliases(KeyStore keyStore) throws Exception {
        return new TreeSet<>(Collections.list(keyStore.aliases()));
    }

    private static KeyStore loadWithBouncyCastle(byte[] content) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12", BOUNCY_CASTLE);
        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore.load(stream, STORE_PASSWORD.toCharArray());
        }
        return keyStore;
    }

    /**
     * Same layout as a JDK legacy PKCS12 store: 3DES private keys, RC2 certificates and a SHA-1 integrity check.
     */
    private static byte[] createLegacyStoreWithDifferentKeyPasswords(KeyStore source) throws Exception {
        PKCS12PfxPduBuilder builder = new PKCS12PfxPduBuilder();
        for (String alias : KEY_PASSWORDS.keySet()) {
            X509Certificate certificate = (X509Certificate) source.getCertificate(alias);
            Key key = source.getKey(alias, STORE_PASSWORD.toCharArray());
            builder.addEncryptedData(new JcePKCSPBEOutputEncryptorBuilder(PKCSObjectIdentifiers.pbeWithSHAAnd40BitRC2_CBC)
                    .setProvider(BOUNCY_CASTLE).build(STORE_PASSWORD.toCharArray()), createCertificateBag(alias, certificate));
            builder.addData(createKeyBag(alias, (PrivateKey) key, certificate, KEY_PASSWORDS.get(alias)));
        }
        return builder.build(new JcePKCS12MacCalculatorBuilder(OIWObjectIdentifiers.idSHA1).setProvider(BOUNCY_CASTLE),
                STORE_PASSWORD.toCharArray()).getEncoded();
    }

    private static PKCS12SafeBag createCertificateBag(String alias, X509Certificate certificate) throws Exception {
        PKCS12SafeBagBuilder bagBuilder = new JcaPKCS12SafeBagBuilder(certificate);
        addAliasAttributes(bagBuilder, alias, certificate);
        return bagBuilder.build();
    }

    private static PKCS12SafeBag createKeyBag(String alias, PrivateKey key, X509Certificate certificate, String keyPassword) throws Exception {
        PKCS12SafeBagBuilder bagBuilder = new JcaPKCS12SafeBagBuilder(key, new JcePKCSPBEOutputEncryptorBuilder(PKCSObjectIdentifiers.pbeWithSHAAnd3_KeyTripleDES_CBC)
                .setProvider(BOUNCY_CASTLE).build(keyPassword.toCharArray()));
        addAliasAttributes(bagBuilder, alias, certificate);
        return bagBuilder.build();
    }

    private static void addAliasAttributes(PKCS12SafeBagBuilder bagBuilder, String alias, X509Certificate certificate) throws Exception {
        bagBuilder.addBagAttribute(PKCS12SafeBag.friendlyNameAttribute, new DERBMPString(alias));
        bagBuilder.addBagAttribute(PKCS12SafeBag.localKeyIdAttribute, new JcaX509ExtensionUtils().createSubjectKeyIdentifier(certificate.getPublicKey()));
    }
}
