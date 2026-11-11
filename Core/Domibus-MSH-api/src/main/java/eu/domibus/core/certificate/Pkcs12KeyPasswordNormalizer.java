package eu.domibus.core.certificate;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.DERNull;
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.Attribute;
import org.bouncycastle.asn1.pkcs.ContentInfo;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.pkcs.SafeBag;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.InputDecryptorProvider;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.OutputEncryptor;
import org.bouncycastle.pkcs.PKCS12MacCalculatorBuilder;
import org.bouncycastle.pkcs.PKCS12PfxPdu;
import org.bouncycastle.pkcs.PKCS12PfxPduBuilder;
import org.bouncycastle.pkcs.PKCS12SafeBag;
import org.bouncycastle.pkcs.PKCS12SafeBagFactory;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfoBuilder;
import org.bouncycastle.pkcs.PKCSException;
import org.bouncycastle.pkcs.jcajce.JcePKCS12MacCalculatorBuilder;
import org.bouncycastle.pkcs.jcajce.JcePKCS12MacCalculatorBuilderProvider;
import org.bouncycastle.pkcs.jcajce.JcePKCSPBEInputDecryptorProviderBuilder;
import org.bouncycastle.pkcs.jcajce.JcePKCSPBEOutputEncryptorBuilder;

import java.io.IOException;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.UnrecoverableKeyException;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.ECParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Makes loadable a PKCS12 store whose private keys have a password different from the store password.
 * Why: BouncyCastle decrypts all the private keys with the store password when loading the store, so it fails on these keys;
 * the SUN provider supports them, but fails when BouncyCastle is registered before SunJCE.
 * What: rebuilds the store in memory with these keys decrypted using the configured private key passwords and
 * re-encrypted with the store password; aliases and certificates are kept. The result is loaded with BouncyCastle.
 * When the store is saved, these keys are encrypted again with their own password, because BouncyCastle writes them with the store password.
 *
 * @author maierga
 * @since 6.0.0
 */
public class Pkcs12KeyPasswordNormalizer {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(Pkcs12KeyPasswordNormalizer.class);

    private static final Provider BOUNCY_CASTLE = new BouncyCastleProvider();

    private static final int ITERATION_COUNT = 10000;

    private static final AlgorithmIdentifier HMAC_SHA256 = new AlgorithmIdentifier(PKCSObjectIdentifiers.id_hmacWithSHA256, DERNull.INSTANCE);

    private static final String UNKNOWN_ALIAS = "unknown alias";

    /**
     * Returns the store content with the private keys having their own password re-encrypted with the store password.
     * Returns empty when the store password is wrong or when all the private keys use the store password.
     *
     * @throws UnrecoverableKeyException if a private key cannot be decrypted with any of the passwords
     */
    public Optional<byte[]> normalize(byte[] content, String storePassword, List<String> privateKeyPasswords)
            throws IOException, PKCSException, OperatorCreationException, UnrecoverableKeyException {
        char[] storePasswordChars = toChars(storePassword);
        PKCS12PfxPdu pfx = new PKCS12PfxPdu(content);
        if (!isMacValid(pfx, storePasswordChars)) {
            LOG.debug("The integrity check of the PKCS12 store failed with the store password, so the private keys are not re-encrypted");
            return Optional.empty();
        }

        PKCS12PfxPduBuilder builder = new PKCS12PfxPduBuilder();
        int reEncryptedKeys = 0;
        for (ContentInfo contentInfo : pfx.getContentInfos()) {
            PKCS12SafeBag[] safeBags = readSafeBags(contentInfo, storePasswordChars);
            PKCS12SafeBag[] normalizedSafeBags = normalizeSafeBags(safeBags, storePasswordChars, privateKeyPasswords);
            reEncryptedKeys += countReplaced(safeBags, normalizedSafeBags);
            addSafeBags(builder, contentInfo, normalizedSafeBags, storePasswordChars);
        }

        if (reEncryptedKeys == 0) {
            LOG.debug("All the private keys of the PKCS12 store use the store password, so none was re-encrypted");
            return Optional.empty();
        }
        LOG.info("Re-encrypted with the store password [{}] private keys of the PKCS12 store having their own password", reEncryptedKeys);
        PKCS12PfxPdu normalizedPfx = builder.build(createMacCalculatorBuilder(), storePasswordChars);
        return Optional.of(normalizedPfx.getEncoded());
    }

    /**
     * Returns the store content with the private keys that had their own password in the previous content encrypted again with it.
     * Only a key having the same alias and the same value in both contents is changed. Returns empty when no key is changed.
     */
    public Optional<byte[]> restoreOwnPasswords(byte[] content, byte[] previousContent, String storePassword, List<String> privateKeyPasswords)
            throws IOException, PKCSException, OperatorCreationException {
        char[] storePasswordChars = toChars(storePassword);
        Map<String, OwnPasswordKey> ownPasswordKeys = readKeysHavingTheirOwnPassword(previousContent, storePasswordChars, privateKeyPasswords);
        if (ownPasswordKeys.isEmpty()) {
            LOG.debug("The previous PKCS12 store has no private keys with their own password, so none is encrypted again with it");
            return Optional.empty();
        }

        PKCS12PfxPdu pfx = new PKCS12PfxPdu(content);
        PKCS12PfxPduBuilder builder = new PKCS12PfxPduBuilder();
        int restoredKeys = 0;
        for (ContentInfo contentInfo : pfx.getContentInfos()) {
            PKCS12SafeBag[] safeBags = readSafeBags(contentInfo, storePasswordChars);
            PKCS12SafeBag[] restoredSafeBags = restoreOwnPasswords(safeBags, storePasswordChars, ownPasswordKeys);
            restoredKeys += countReplaced(safeBags, restoredSafeBags);
            addSafeBags(builder, contentInfo, restoredSafeBags, storePasswordChars);
        }

        if (restoredKeys == 0) {
            LOG.debug("The private keys of the PKCS12 store already have their own password, so none was encrypted again");
            return Optional.empty();
        }
        LOG.info("Encrypted again with their own password [{}] private keys of the PKCS12 store", restoredKeys);
        PKCS12PfxPdu restoredPfx = builder.build(createMacCalculatorBuilder(), storePasswordChars);
        return Optional.of(restoredPfx.getEncoded());
    }

    private record OwnPasswordKey(PrivateKeyInfo privateKey, String password) {
    }

    private Map<String, OwnPasswordKey> readKeysHavingTheirOwnPassword(byte[] content, char[] storePassword, List<String> privateKeyPasswords)
            throws IOException, PKCSException {
        PKCS12PfxPdu pfx = new PKCS12PfxPdu(content);
        if (!isMacValid(pfx, storePassword)) {
            LOG.debug("The integrity check of the previous PKCS12 store failed with the store password, so its private keys are not read");
            return Collections.emptyMap();
        }
        Map<String, OwnPasswordKey> keys = new HashMap<>();
        for (ContentInfo contentInfo : pfx.getContentInfos()) {
            for (PKCS12SafeBag safeBag : readSafeBags(contentInfo, storePassword)) {
                String alias = getAlias(safeBag);
                readKeyHavingItsOwnPassword(safeBag, storePassword, privateKeyPasswords)
                        .filter(key -> !UNKNOWN_ALIAS.equals(alias))
                        .ifPresent(key -> keys.put(alias, key));
            }
        }
        return keys;
    }

    private Optional<OwnPasswordKey> readKeyHavingItsOwnPassword(PKCS12SafeBag safeBag, char[] storePassword, List<String> privateKeyPasswords) {
        if (!isShroudedKeyBag(safeBag)) {
            return Optional.empty();
        }
        PKCS8EncryptedPrivateKeyInfo encryptedKey = (PKCS8EncryptedPrivateKeyInfo) safeBag.getBagValue();
        if (decrypt(encryptedKey, storePassword).isPresent()) {
            return Optional.empty();
        }
        for (String password : privateKeyPasswords) {
            Optional<PrivateKeyInfo> privateKey = decrypt(encryptedKey, toChars(password));
            if (privateKey.isPresent()) {
                return Optional.of(new OwnPasswordKey(privateKey.get(), password));
            }
        }
        return Optional.empty();
    }

    private PKCS12SafeBag[] restoreOwnPasswords(PKCS12SafeBag[] safeBags, char[] storePassword, Map<String, OwnPasswordKey> ownPasswordKeys)
            throws OperatorCreationException {
        List<PKCS12SafeBag> result = new ArrayList<>();
        for (PKCS12SafeBag safeBag : safeBags) {
            result.add(restoreOwnPassword(safeBag, storePassword, ownPasswordKeys));
        }
        return result.toArray(new PKCS12SafeBag[0]);
    }

    private PKCS12SafeBag restoreOwnPassword(PKCS12SafeBag safeBag, char[] storePassword, Map<String, OwnPasswordKey> ownPasswordKeys)
            throws OperatorCreationException {
        String alias = getAlias(safeBag);
        OwnPasswordKey ownPasswordKey = ownPasswordKeys.get(alias);
        if (ownPasswordKey == null || !isShroudedKeyBag(safeBag)) {
            return safeBag;
        }
        Optional<PrivateKeyInfo> privateKey = decrypt((PKCS8EncryptedPrivateKeyInfo) safeBag.getBagValue(), storePassword);
        if (privateKey.isEmpty() || !isSameKey(privateKey.get(), ownPasswordKey.privateKey())) {
            return safeBag;
        }
        LOG.debug("Encrypting again with its own password the private key [{}]", alias);
        return reEncrypt(safeBag, privateKey.get(), toChars(ownPasswordKey.password()));
    }

    /**
     * Compares the key values, because the same key can be encoded differently by different providers,
     * e.g. an EC key with or without its curve and public key.
     */
    private boolean isSameKey(PrivateKeyInfo privateKey, PrivateKeyInfo otherPrivateKey) {
        try {
            PrivateKey key = BouncyCastleProvider.getPrivateKey(privateKey);
            PrivateKey otherKey = BouncyCastleProvider.getPrivateKey(otherPrivateKey);
            if (key == null || otherKey == null) {
                LOG.debug("Could not read the private keys to compare them");
                return false;
            }
            if (key instanceof RSAPrivateKey rsaKey && otherKey instanceof RSAPrivateKey otherRsaKey) {
                return rsaKey.getModulus().equals(otherRsaKey.getModulus())
                        && rsaKey.getPrivateExponent().equals(otherRsaKey.getPrivateExponent());
            }
            if (key instanceof ECPrivateKey ecKey && otherKey instanceof ECPrivateKey otherEcKey) {
                return ecKey.getS().equals(otherEcKey.getS()) && isSameCurve(ecKey.getParams(), otherEcKey.getParams());
            }
            return key.equals(otherKey);
        } catch (IOException e) {
            LOG.debug("Could not compare the private keys", e);
            return false;
        }
    }

    private boolean isSameCurve(ECParameterSpec curve, ECParameterSpec otherCurve) {
        return curve.getCurve().equals(otherCurve.getCurve())
                && curve.getGenerator().equals(otherCurve.getGenerator())
                && curve.getOrder().equals(otherCurve.getOrder())
                && curve.getCofactor() == otherCurve.getCofactor();
    }

    private boolean isShroudedKeyBag(PKCS12SafeBag safeBag) {
        return PKCSObjectIdentifiers.pkcs8ShroudedKeyBag.equals(safeBag.getType());
    }

    private boolean isMacValid(PKCS12PfxPdu pfx, char[] storePassword) throws PKCSException {
        if (!pfx.hasMac()) {
            LOG.debug("The private key has no MAC attached so skipping MAC validation");
            return true;
        }
        return pfx.isMacValid(new JcePKCS12MacCalculatorBuilderProvider().setProvider(BOUNCY_CASTLE), storePassword);
    }

    private PKCS12SafeBag[] readSafeBags(ContentInfo contentInfo, char[] storePassword) throws PKCSException {
        if (isEncrypted(contentInfo)) {
            InputDecryptorProvider decryptorProvider = createDecryptorProvider(storePassword);
            PKCS12SafeBagFactory safeBagFactory = new PKCS12SafeBagFactory(contentInfo, decryptorProvider);
            return safeBagFactory.getSafeBags();
        }
        return new PKCS12SafeBagFactory(contentInfo).getSafeBags();
    }

    private PKCS12SafeBag[] normalizeSafeBags(PKCS12SafeBag[] safeBags, char[] storePassword, List<String> privateKeyPasswords)
            throws OperatorCreationException, UnrecoverableKeyException {
        List<PKCS12SafeBag> result = new ArrayList<>();
        for (PKCS12SafeBag safeBag : safeBags) {
            result.add(normalizeSafeBag(safeBag, storePassword, privateKeyPasswords));
        }
        return result.toArray(new PKCS12SafeBag[0]);
    }

    private PKCS12SafeBag normalizeSafeBag(PKCS12SafeBag safeBag, char[] storePassword, List<String> privateKeyPasswords)
            throws OperatorCreationException, UnrecoverableKeyException {
        if (!isShroudedKeyBag(safeBag)) {
            return safeBag;
        }
        PKCS8EncryptedPrivateKeyInfo encryptedKey = (PKCS8EncryptedPrivateKeyInfo) safeBag.getBagValue();
        if (decrypt(encryptedKey, storePassword).isPresent()) {
            return safeBag;
        }

        String alias = getAlias(safeBag);
        PrivateKeyInfo privateKey = decryptWithPrivateKeyPasswords(encryptedKey, privateKeyPasswords)
                .orElseThrow(() -> new UnrecoverableKeyException("Could not decrypt the private key [" + alias
                        + "] with the store password or with any of the configured private key passwords"));
        LOG.debug("Re-encrypting with the store password the private key [{}] having its own password", alias);
        return reEncrypt(safeBag, privateKey, storePassword);
    }

    private Optional<PrivateKeyInfo> decryptWithPrivateKeyPasswords(PKCS8EncryptedPrivateKeyInfo encryptedKey, List<String> privateKeyPasswords) {
        return privateKeyPasswords.stream()
                .map(password -> decrypt(encryptedKey, toChars(password)))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /**
     * A wrong password fails the padding check or, rarely, produces content that is not a private key.
     */
    private Optional<PrivateKeyInfo> decrypt(PKCS8EncryptedPrivateKeyInfo encryptedKey, char[] password) {
        try {
            InputDecryptorProvider decryptorProvider = createDecryptorProvider(password);
            PrivateKeyInfo privateKey = encryptedKey.decryptPrivateKeyInfo(decryptorProvider);
            return Optional.of(privateKey);
        } catch (Exception e) {
            LOG.trace("Could not decrypt the private key with the provided password", e);
            return Optional.empty();
        }
    }

    private PKCS12SafeBag reEncrypt(PKCS12SafeBag safeBag, PrivateKeyInfo privateKey, char[] password) throws OperatorCreationException {
        OutputEncryptor encryptor = createEncryptor(password);
        PKCS8EncryptedPrivateKeyInfo encryptedKey = new PKCS8EncryptedPrivateKeyInfoBuilder(privateKey).build(encryptor);
        SafeBag reEncryptedSafeBag = new SafeBag(PKCSObjectIdentifiers.pkcs8ShroudedKeyBag, encryptedKey.toASN1Structure(),
                safeBag.toASN1Structure().getBagAttributes());
        return new PKCS12SafeBag(reEncryptedSafeBag);
    }

    private int countReplaced(PKCS12SafeBag[] safeBags, PKCS12SafeBag[] normalizedSafeBags) {
        int replaced = 0;
        for (int i = 0; i < safeBags.length; i++) {
            if (safeBags[i] != normalizedSafeBags[i]) {
                replaced++;
            }
        }
        return replaced;
    }

    private void addSafeBags(PKCS12PfxPduBuilder builder, ContentInfo contentInfo, PKCS12SafeBag[] safeBags, char[] storePassword)
            throws IOException, OperatorCreationException {
        if (isEncrypted(contentInfo)) {
            builder.addEncryptedData(createEncryptor(storePassword), safeBags);
            return;
        }
        for (PKCS12SafeBag safeBag : safeBags) {
            builder.addData(safeBag);
        }
    }

    private boolean isEncrypted(ContentInfo contentInfo) {
        return PKCSObjectIdentifiers.encryptedData.equals(contentInfo.getContentType());
    }

    private String getAlias(PKCS12SafeBag safeBag) {
        Attribute[] attributes = safeBag.getAttributes();
        if (attributes == null) {
            return UNKNOWN_ALIAS;
        }
        return Arrays.stream(attributes)
                .filter(attribute -> PKCS12SafeBag.friendlyNameAttribute.equals(attribute.getAttrType()))
                .map(attribute -> attribute.getAttrValues().getObjectAt(0))
                .filter(ASN1String.class::isInstance)
                .map(value -> ((ASN1String) value).getString())
                .findFirst()
                .orElse(UNKNOWN_ALIAS);
    }

    private InputDecryptorProvider createDecryptorProvider(char[] password) {
        return new JcePKCSPBEInputDecryptorProviderBuilder()
                .setProvider(BOUNCY_CASTLE)
                .build(password);
    }

    private OutputEncryptor createEncryptor(char[] password) throws OperatorCreationException {
        return new JcePKCSPBEOutputEncryptorBuilder(NISTObjectIdentifiers.id_aes256_CBC)
                .setPRF(HMAC_SHA256)
                .setIterationCount(ITERATION_COUNT)
                .setProvider(BOUNCY_CASTLE)
                .build(password);
    }

    private PKCS12MacCalculatorBuilder createMacCalculatorBuilder() {
        return new JcePKCS12MacCalculatorBuilder(NISTObjectIdentifiers.id_sha256)
                .setIterationCount(ITERATION_COUNT)
                .setProvider(BOUNCY_CASTLE);
    }

    private char[] toChars(String password) {
        if (password == null) {
            return new char[0];
        }
        return password.toCharArray();
    }
}
