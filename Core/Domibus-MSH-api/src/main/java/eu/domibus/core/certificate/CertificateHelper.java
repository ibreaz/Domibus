package eu.domibus.core.certificate;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.HsmKeyStoreContentInfo;
import eu.domibus.api.pki.PrivateKeyPasswordProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.UnrecoverableKeyException;
import java.security.Provider;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Service
public class CertificateHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CertificateHelper.class);

    private final Pkcs12KeyPasswordNormalizer pkcs12KeyPasswordNormalizer = new Pkcs12KeyPasswordNormalizer();

    public enum StoreType {
        PKCS12("p12", "pfx"),
        JKS("jks");

        // set of enum names
        private static final Set<String> NAMES = Arrays.stream(values())
                .map(Enum::name)
                .collect(Collectors.toUnmodifiableSet());

        // reverse lookup map
        private static final Map<String, StoreType> BY_FILE_EXTENSION = Arrays.stream(values())
                .flatMap(type -> type.acceptedFileExtensions.stream()
                        .map(ext -> Map.entry(ext, type)))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

        private final String fileExtension;

        private final Set<String> acceptedFileExtensions = new HashSet<>();

        StoreType(String fileExtension, String... extraFileExtensions) {
            this.fileExtension = fileExtension;
            this.acceptedFileExtensions.add(fileExtension);
            Optional.ofNullable(extraFileExtensions).map(Arrays::asList).ifPresent(acceptedFileExtensions::addAll);
        }

        /** Main lower-case file extensions for stores of this type. */
        public String fileExtension() {
            return fileExtension;
        }

        /** Set of lower-case file extensions accepted for stores of this type. */
        public Set<String> allowedFileExtensions() {
            return Collections.unmodifiableSet(acceptedFileExtensions);
        }

        /**
         * Resolves a store type name, ignoring case.
         *
         * @return the store type corresponding to the provided value
         * @throws DomibusCertificateException if the name is not a supported store type
         */
        public static StoreType fromName(String storeType) {
            try {
                return StoreType.valueOf(storeType.toUpperCase());
            } catch (IllegalArgumentException | NullPointerException ex) {
                LOG.warn("Unknown store type: [{}]. Supported store types are: [{}]", storeType, NAMES);
                throw new DomibusCertificateException("Invalid store type: " + storeType);
            }
        }

        /**
         * Resolves a store type from a store file's extension, ignoring case.
         *
         * @return the store type corresponding to the provided value
         * @throws DomibusCertificateException if no store type matches the file's extension
         */
        public static StoreType fromFileExtension(String fileExtension) {
            StoreType type = BY_FILE_EXTENSION.get(fileExtension.toLowerCase());
            if (type == null) {
                throw new DomibusCertificateException("Unsupported store file extension: [" + fileExtension + "]");
            }
            return type;
        }

    }

    public KeyStore getNewKeystore(String type) throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        return getNewKeystoreInternally(type, null, null, null);
    }

    public KeyStore getNewKeystore(String type, String provider) throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        return getNewKeystoreInternally(type, provider, null, null);
    }

    /**
     * Creates an empty store with the supplied provider when it supports the type.
     * Unsupported types, including JKS for BC, retain normal JCA selection.
     *
     * @param provider the non-null provider selected by the caller
     * @return an initialized, empty store without changing the JVM provider list
     */
    public KeyStore getNewKeystore(String type, Provider provider) throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        return loadKeyStoreWithProvider(type, provider, null, null);
    }

    /**
     * Loads content with the supplied provider when it supports the store type.
     * Provider selection is final before loading: a wrong password, corrupt store
     * or incompatible encoding fails instead of retrying with another provider.
     *
     * @param provider the non-null provider selected by the caller
     * @return the loaded store; unsupported types retain normal JCA selection
     * @throws CryptoException if the selected implementation cannot load the store
     */
    public KeyStore getNewKeystore(String type, byte[] content, String storePassword, Provider provider) {
        try (InputStream stream = new ByteArrayInputStream(content)) {
            return loadKeyStoreWithProvider(type, provider, stream, storePassword);
        } catch (KeyStoreException | CertificateException | IOException | NoSuchAlgorithmException e) {
            throw new CryptoException("Could not load store having type " + type, e);
        }
    }

    /**
     * Selects one implementation before loading; the caller owns and closes the
     * input stream. A null stream creates an empty store.
     */
    private KeyStore loadKeyStoreWithProvider(String type, Provider provider, InputStream content, String storePassword) throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        KeyStore instance;
        if (provider.getService("KeyStore", type) != null) {
            instance = KeyStore.getInstance(type, provider);
        } else {
            LOG.debug("Provider [{}] does not support keystore type [{}], using the default provider", provider.getName(), type);
            instance = KeyStore.getInstance(type);
        }
        // The JDK PKCS12 implementation requires an empty password instead of null.
        char[] storePasswordChars = storePassword == null ? new char[0] : storePassword.toCharArray();
        instance.load(content, storePasswordChars);
        return instance;
    }

    private KeyStore loadWithFallbackToBouncyCastle(String type, byte[] content, String storePassword) {
        // Try the default provider first (which respects domibus.security.provider.bouncyCastle.position),
        // falling back to BouncyCastle if the default provider cannot load the store:
        // - PKCS#12: Supports both Oracle/SUN stores (UTF-16BE password encoding, loaded directly by
        //   the default SUN provider) and modern OpenSSL 3 stores (PBKDF2 with UTF-8 password encoding,
        //   which fail on WebLogic/SUN with BadPaddingException and fall back to BC).
        // - JKS: Loaded directly by the default provider (BC does not support JKS).
        KeyStore keyStore = null;
        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore = getNewKeystoreInternally(type, null, stream, storePassword);
        } catch (Exception e) {
            LOG.warn("Could not load store having type [{}] with default provider, attempting fallback to BouncyCastle provider: {}",
                    type, e.getMessage());
        }

        if (keyStore != null) {
            return keyStore;
        }

        try (InputStream stream = new ByteArrayInputStream(content)) {
            keyStore = getNewKeystoreInternally(type, BouncyCastleProvider.PROVIDER_NAME, stream, storePassword);
        } catch (Exception ex) {
            throw new CryptoException("Could not load store having type " + type, ex);
        }

        if (keyStore == null) {
            throw new CryptoException("Could not load store having type" + type);
        }

        return keyStore;
    }

    /**
     * Loads a store with the default provider, falling back to BouncyCastle. When a PKCS12 store still cannot be loaded, its private keys
     * having their own password are re-encrypted with the store password and the store is loaded again with BouncyCastle.
     *
     * @param privateKeyPasswordProvider provides the passwords to try for the private keys; called only when the store cannot be loaded
     */
    public KeyStore getNewKeystore(String type, byte[] content, String storePassword, PrivateKeyPasswordProvider privateKeyPasswordProvider) {
        try {
            return loadWithFallbackToBouncyCastle(type, content, storePassword);
        } catch (CryptoException loadError) {
            if (!isPkcs12(type)) {
                throw loadError;
            }
            return loadWithNormalizedPrivateKeys(content, storePassword, privateKeyPasswordProvider.getPrivateKeyPasswords(), loadError);
        }
    }

    /**
     * Returns the content of a PKCS12 store with the private keys that had their own password in the previous content encrypted again with it.
     * Other stores, or a content that cannot be changed, are returned unchanged.
     *
     * @param previousContentSupplier provides the content being overwritten, or null when there is none; called only for PKCS12 stores
     */
    public byte[] restorePrivateKeyPasswords(String type, byte[] content, Supplier<byte[]> previousContentSupplier, String storePassword,
                                             PrivateKeyPasswordProvider privateKeyPasswordProvider) {
        if (!isPkcs12(type)) {
            return content;
        }
        byte[] previousContent = previousContentSupplier.get();
        List<String> privateKeyPasswords = privateKeyPasswordProvider.getPrivateKeyPasswords();
        if (previousContent == null || privateKeyPasswords.isEmpty()) {
            LOG.debug("No previous PKCS12 store content or no private key passwords, so the private keys keep the store password");
            return content;
        }
        try {
            return pkcs12KeyPasswordNormalizer.restoreOwnPasswords(content, previousContent, storePassword, privateKeyPasswords).orElse(content);
        } catch (Exception e) {
            LOG.warn("Could not encrypt again the private keys of the PKCS12 store with their own password: {}", e.getMessage());
            return content;
        }
    }

    private boolean isPkcs12(String type) {
        return StoreType.PKCS12.name().equalsIgnoreCase(type);
    }

    private KeyStore loadWithNormalizedPrivateKeys(byte[] content, String storePassword, List<String> privateKeyPasswords, CryptoException loadError) {
        Optional<byte[]> normalizedContent = normalizePrivateKeys(content, storePassword, privateKeyPasswords, loadError);
        if (normalizedContent.isEmpty()) {
            throw loadError;
        }

        try (InputStream stream = new ByteArrayInputStream(normalizedContent.get())) {
            return getNewKeystoreInternally(StoreType.PKCS12.name(), BouncyCastleProvider.PROVIDER_NAME, stream, storePassword);
        } catch (Exception ex) {
            throw new CryptoException("Could not load store having type PKCS12 after re-encrypting its private keys with the store password", ex);
        }
    }

    private Optional<byte[]> normalizePrivateKeys(byte[] content, String storePassword, List<String> privateKeyPasswords, CryptoException loadError) {
        if (privateKeyPasswords.isEmpty()) {
            LOG.debug("No private key passwords provided, so the private keys of the PKCS12 store are not re-encrypted");
            return Optional.empty();
        }
        try {
            return pkcs12KeyPasswordNormalizer.normalize(content, storePassword, privateKeyPasswords);
        } catch (UnrecoverableKeyException ex) {
            CryptoException cryptoException = new CryptoException("Could not load store having type PKCS12: " + ex.getMessage(), ex);
            cryptoException.addSuppressed(loadError);
            throw cryptoException;
        } catch (Exception ex) {
            LOG.warn("Could not re-encrypt the private keys of the PKCS12 store with the store password: {}", ex.getMessage());
            loadError.addSuppressed(ex);
            return Optional.empty();
        }
    }

    protected KeyStore getNewKeystoreInternally(String type, String provider, InputStream content, String storePassword) throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        KeyStore instance = createKeystore(type, provider);
        char[] storePasswordChars = Optional.ofNullable(storePassword)
                .map(String::toCharArray)
                .orElse(new char[0]); // The JDK PKCS12 keystore (the BC variants seem fine) fail when provided with a null password
        instance.load(content, storePasswordChars);
        return instance;
    }

    protected KeyStore createKeystore(String type, String provider) throws KeyStoreException {
        if (StringUtils.isBlank(provider)) {
            LOG.debug("The provider [{}] is blank for keystore type [{}], using the default provider", provider, type);
            return KeyStore.getInstance(type);
        }
        try {
            return KeyStore.getInstance(type, provider);
        } catch (NoSuchProviderException | KeyStoreException ex) {
            LOG.debug("The provider [{}] not available for keystore type [{}], falling back to default provider", provider, type, ex);
            return KeyStore.getInstance(type);
        }
    }

    /**
     * Validates the truststore type with the file extension
     *
     * @param storeType     the type of the trust: pkcs12, jks
     * @param storeFileName the name of the truststore file
     */
    public void validateStoreType(String storeType, String storeFileName) {
        if (StringUtils.isBlank(storeFileName)) {
            throw new DomibusCertificateException("Store file name is empty");
        }

        LOG.debug("Checking file extension for file named [{}]", storeFileName);
        String fileType = FilenameUtils.getExtension(storeFileName).toLowerCase();
        if (StringUtils.isBlank(fileType)) {
            throw new DomibusCertificateException("Store file extension is empty for the file named [" + storeFileName + "]");
        }

        Set<String> storeFileExtensions = getAllowedStoreFileExtensions(storeType);
        if (!storeFileExtensions.contains(fileType)) {
            throw new DomibusCertificateException("Store file extension [" + fileType + "] should match the configured truststore type [" + storeType + "].");
        }
    }

    public void validateStoreFileName(String storeFileName) {
        String fileExtension = FilenameUtils.getExtension(storeFileName).toLowerCase();
        StoreType.fromFileExtension(fileExtension);
        LOG.debug("Valid file type [{}]", fileExtension);
    }

    public String getStoreTypeSafely(String storeFileName) {
        try {
            return getStoreType(storeFileName);
        } catch (DomibusCertificateException e) {
            return null;
        }
    }

    public String getStoreType(String storeFileName) {
        return StoreType.fromFileExtension(FilenameUtils.getExtension(storeFileName)).name().toLowerCase();
    }

    public String getStoreFileExtension(String storeType) {
        return StoreType.fromName(storeType).fileExtension();
    }

    public Set<String> getAllowedStoreFileExtensions(String storeType) {
        return StoreType.fromName(storeType).allowedFileExtensions();
    }

    public boolean containsAndIdentical(KeyStore keystore, String alias, X509Certificate certificate) {
        try {
            if (!keystore.containsAlias(alias)) {
                LOG.debug("The store [{}] does not contain alias [{}]", keystore, alias);
                return false;
            }
            X509Certificate cert = (X509Certificate) keystore.getCertificate(alias);
            if (certificateAreEqual(certificate, cert)) {
                LOG.debug("The store [{}] contains a certificate with alias [{}] and it is the same as [{}]", keystore, alias, certificate);
                return true;
            }
            LOG.debug("The store [{}] contains a certificate with alias [{}] but it is different than [{}]", keystore, alias, certificate);
            return false;
        } catch (KeyStoreException e) {
            throw new CryptoException("Error while trying to get the alias from the store. This should never happen", e);
        } catch (CertificateEncodingException e) {
            throw new CryptoException("Error while comparing certificates. This should never happen", e);
        }
    }

    private boolean certificateAreEqual(X509Certificate certificate, X509Certificate cert) throws CertificateEncodingException {
        return Arrays.equals(certificate.getEncoded(), cert.getEncoded());
    }

    public KeyStoreContentInfo createStoreContentInfo(String storeName, byte[] storeContent, String storeType, String storePassword) {
        return createStoreContentInfo(storeName, null, storeContent, storePassword, storeType, false);
    }

    public KeyStoreContentInfo createStoreContentInfo(String storeName, String storeFileName, byte[] storeContent, String storePassword) {
        return createStoreContentInfo(storeName, storeFileName, storeContent, storePassword, false);
    }

    public KeyStoreContentInfo createStoreContentInfo(String storeName, String storeFileName, byte[] storeContent, String storePassword, boolean allowChangingDiskStoreProps) {
        if (StringUtils.isNotEmpty(storeFileName)) {
            validateStoreFileName(storeFileName);
        }
        String storeType = getStoreType(storeFileName);

        return createStoreContentInfo(storeName, storeFileName, storeContent, storePassword, storeType, allowChangingDiskStoreProps);
    }

    public KeyStoreContentInfo createPkcs11KeyStoreContentInfo(String storeName, String storeFileName, KeyStore keyStore,
                                                               String storePassword, String storeType, boolean allowChangingDiskStoreProps) {
        HsmKeyStoreContentInfo storeInfo = new HsmKeyStoreContentInfo();
        storeInfo.setName(storeName);
        storeInfo.setFileName(storeFileName);
        storeInfo.setKeyStore(keyStore);
        storeInfo.setPassword(storePassword);
        storeInfo.setType(storeType);
        storeInfo.setAllowChangingDiskStoreProps(allowChangingDiskStoreProps);

        return storeInfo;
    }

    public KeyStoreContentInfo createStoreContentInfo(String storeName, String storeFileName, byte[] storeContent,
                                                      String storePassword, String storeType, boolean allowChangingDiskStoreProps) {
        KeyStoreContentInfo storeInfo = new KeyStoreContentInfo();
        storeInfo.setName(storeName);
        storeInfo.setFileName(storeFileName);
        storeInfo.setContent(storeContent);
        storeInfo.setPassword(storePassword);
        storeInfo.setType(storeType);
        storeInfo.setAllowChangingDiskStoreProps(allowChangingDiskStoreProps);

        return storeInfo;
    }

}
