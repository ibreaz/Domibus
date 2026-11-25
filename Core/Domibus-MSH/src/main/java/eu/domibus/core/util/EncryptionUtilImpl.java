package eu.domibus.core.util;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.util.EncryptionUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@Service
public class EncryptionUtilImpl implements EncryptionUtil {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(EncryptionUtilImpl.class);

    public static final String ALGORITHM = "AES";
    public static final String CIPHER = "AES/GCM/NoPadding";
    public static final int INIT_VECTOR_LENGTH = 12;
    public static final int GCM_TLEN = 128;

    private final SecurityProviderService securityProviderService;

    /** Uses the configured provider selection for property and payload encryption. */
    public EncryptionUtilImpl(SecurityProviderService securityProviderService) {
        this.securityProviderService = securityProviderService;
    }

    public SecretKey getSecretKey(byte[] secretKey) {
        return new SecretKeySpec(secretKey, ALGORITHM);
    }

    public GCMParameterSpec getSecretKeySpec(byte[] IV) {
        return new GCMParameterSpec(GCM_TLEN, IV);
    }

    /** Generates an AES key, selecting BC and its randomness only when forcing is enabled. */
    public SecretKey generateSecretKey() {
        LOG.debug("Generating secret key");

        KeyGenerator keyGenerator = null;
        try {
            keyGenerator = securityProviderService.isBouncyCastleSelectionForced()
                    ? KeyGenerator.getInstance(ALGORITHM, securityProviderService.getProvider())
                    : KeyGenerator.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            throw new DomibusEncryptionException(String.format("No algorithm found for [%s]", ALGORITHM), e);
        }
        if (securityProviderService.isBouncyCastleSelectionForced()) {
            SecureRandom secureRandom = securityProviderService.newSecureRandom();
            keyGenerator.init(256, secureRandom);
        } else {
            keyGenerator.init(256);
        }
        final SecretKey secretKey = keyGenerator.generateKey();

        LOG.debug("Finished Generating secret key");
        return secretKey;
    }

    /** Generates a fresh GCM initialization vector using the configured random provider. */
    public byte[] generateIV() {
        LOG.debug("Generating initialization vector");

        byte[] IV = new byte[INIT_VECTOR_LENGTH];
        SecureRandom random = securityProviderService.newSecureRandom();
        random.nextBytes(IV);

        LOG.debug("Finished generating initialization vector");
        return IV;
    }

    /** Initializes the GCM encryption cipher with the configured provider and randomness. */
    public Cipher getEncryptCipher(SecretKey key, GCMParameterSpec ivSpec) {
        return getInitializedCipher(Cipher.ENCRYPT_MODE, key, ivSpec);
    }

    /** Initializes the GCM decryption cipher with the configured provider and randomness. */
    public Cipher getDecryptCipher(SecretKey key, GCMParameterSpec ivSpec) {
        return getInitializedCipher(Cipher.DECRYPT_MODE, key, ivSpec);
    }

    /**
     * Creates a fresh GCM cipher and applies the same provider/randomness policy in both directions.
     *
     * @param operationMode either {@link Cipher#ENCRYPT_MODE} or {@link Cipher#DECRYPT_MODE}
     * @param key AES key whose encoded bytes initialize the cipher
     * @param ivSpec GCM parameters, including the initialization vector
     * @return initialized cipher owned by the caller
     * @throws DomibusEncryptionException if the cipher, key or parameters cannot be initialized
     */
    private Cipher getInitializedCipher(int operationMode, SecretKey key, GCMParameterSpec ivSpec) {
        Cipher cipher = getCipher();
        SecretKeySpec keySpec = new SecretKeySpec(key.getEncoded(), ALGORITHM);
        try {
            if (securityProviderService.isBouncyCastleSelectionForced()) {
                SecureRandom secureRandom = securityProviderService.newSecureRandom();
                cipher.init(operationMode, keySpec, ivSpec, secureRandom);
            } else {
                cipher.init(operationMode, keySpec, ivSpec);
            }
        } catch (InvalidKeyException | InvalidAlgorithmParameterException e) {
            String operation = operationMode == Cipher.ENCRYPT_MODE ? "encrypt" : "decrypt";
            throw new DomibusEncryptionException("Error initializing cipher for " + operation + " mode", e);
        }
        return cipher;
    }

    public byte[] encrypt(byte[] content, SecretKey key, GCMParameterSpec ivSpec) {
        //Get Cipher Instance
        Cipher cipher = getEncryptCipher(key, ivSpec);

        //Perform Encryption
        byte[] cipherText = new byte[0];
        try {
            cipherText = cipher.doFinal(content);
        } catch (IllegalBlockSizeException | BadPaddingException e) {
            throw new DomibusEncryptionException("Error while encrypting", e);
        }

        return cipherText;
    }

    public String decrypt(byte[] cipherText, SecretKey key, GCMParameterSpec ivSpec) {
        //Get Cipher Instance
        Cipher cipher = getDecryptCipher(key, ivSpec);

        //Perform Decryption
        byte[] decryptedText = new byte[0];
        try {
            decryptedText = cipher.doFinal(cipherText);
        } catch (IllegalBlockSizeException | BadPaddingException e) {
            throw new DomibusEncryptionException("Error while decrypting", e);
        }

        return new String(decryptedText, StandardCharsets.UTF_8);
    }

    /** Creates a GCM cipher; disabled forcing preserves normal JCA provider selection. */
    protected Cipher getCipher() {
        try {
            return securityProviderService.isBouncyCastleSelectionForced()
                    ? Cipher.getInstance(CIPHER, securityProviderService.getProvider())
                    : Cipher.getInstance(CIPHER);
        } catch (NoSuchAlgorithmException | NoSuchPaddingException e) {
            throw new DomibusEncryptionException(String.format("Error getting cipher [%s]", CIPHER), e);
        }
    }
}
