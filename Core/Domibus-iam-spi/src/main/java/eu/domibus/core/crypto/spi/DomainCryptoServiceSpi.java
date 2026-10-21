package eu.domibus.core.crypto.spi;

import eu.domibus.core.crypto.spi.model.KeyStoreContentInfoDTO;
import eu.domibus.core.crypto.spi.model.TrustContext;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.ext.domain.ValidationIssueDTO;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.CryptoType;
import org.apache.wss4j.common.ext.WSSecurityException;

import javax.security.auth.callback.CallbackHandler;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * @author Cosmin Baciu
 * @see org.apache.wss4j.common.crypto.CryptoBase
 * @since 4.0
 * <p>
 * Same methods as CryptoBase defined in the IAM api. Will be used as a delegate by core DomainCryptoService
 */
public interface DomainCryptoServiceSpi {

    X509Certificate[] getX509Certificates(CryptoType cryptoType) throws WSSecurityException;

    String getX509Identifier(X509Certificate cert) throws WSSecurityException;

    PrivateKey getPrivateKey(X509Certificate certificate, CallbackHandler callbackHandler) throws WSSecurityException;

    PrivateKey getPrivateKey(PublicKey publicKey, CallbackHandler callbackHandler) throws WSSecurityException;

    PrivateKey getPrivateKey(String identifier, String password) throws WSSecurityException;

    void verifyTrust(PublicKey publicKey) throws WSSecurityException;

    void verifyTrust(X509Certificate[] certs, boolean enableRevocation, Collection<Pattern> subjectCertConstraints, Collection<Pattern> issuerCertConstraints) throws WSSecurityException;

    //if this method is implemented by the custom implementation, the method eu.domibus.core.crypto.spi.DomainCryptoServiceSpi.verifyTrust(java.security.cert.X509Certificate[], boolean, java.util.Collection<java.util.regex.Pattern>, java.util.Collection<java.util.regex.Pattern>)
    //should not be implemented
    default void verifyTrust(X509Certificate[] certs,
                             boolean enableRevocation,
                             Collection<Pattern> subjectCertConstraints,
                             Collection<Pattern> issuerCertConstraints,
                             UserMessageDTO userMessageDTO,
                             SecurityProfileDTO securityProfileDTO) throws WSSecurityException {
        //to be implemented by the custom implementation
    }

    /**
     * Called after the two other verifyTrust methods, when Domibus knows a UserMessage for the received message, with
     * that UserMessage and the party expected to have signed the received message:
     * <ul>
     *     <li>for a received UserMessage: that UserMessage, signed by its From party;</li>
     *     <li>for a received receipt or error: the UserMessage this access point sent and the signal answers, signed by
     *     its To party; in the response to a push, and as a request of its own (e.g. the receipt for a pulled
     *     UserMessage).</li>
     * </ul>
     * It is not called for a received pull request, nor for a UserMessage received in the response to a pull request:
     * for those, only the two other verifyTrust methods are called, and Domibus authorizes them afterwards.
     */
    default void verifyTrust(TrustContext trustContext) throws WSSecurityException {
        //to be implemented by the custom implementation
    }

    String getDefaultX509Identifier() throws WSSecurityException;
    /* END - Methods required to be implemented by the org.apache.wss4j.common.crypto.CryptoBase */

    String getPrivateKeyPassword(String alias);

    /**
     * @deprecated use {@link #resetTrustStore()} instead
     */
    void refreshTrustStore();

    void replaceTrustStore(byte[] storeContent, String storeFileName, String storePassword);

    default void replaceTrustStore(KeyStoreContentInfoDTO keyStoreContentInfoDTO) {
        replaceTrustStore(keyStoreContentInfoDTO.getContent(), keyStoreContentInfoDTO.getFileName(), keyStoreContentInfoDTO.getPassword());
    }

    /**
     * Loads the KeyStore specified by the location and password
     *
     * @param storeFileLocation the location of the trust store file
     * @param storePassword   the password of the trust store file
     */
    void replaceTrustStore(String storeFileLocation, String storePassword);

    KeyStore getKeyStore();

    KeyStore getTrustStore();

    Crypto getCrypto();

    X509Certificate getCertificateFromKeyStore(String alias) throws KeyStoreException;

    boolean isCertificateChainValid(String alias) throws DomibusCertificateSpiException;

    default boolean addCertificateToTrustStore(X509Certificate certificate, String alias, boolean overwrite) {
        return addCertificate(certificate, alias, overwrite);
    }

    default void addCertificatesToTrustStore(List<CertificateEntrySpi> certificates, boolean overwrite) {
        addCertificate(certificates, overwrite);
    }

    X509Certificate getCertificateFromTrustStore(String alias) throws KeyStoreException;

    default boolean removeCertificateFromTrustStore(String alias) {
        return removeCertificate(alias);
    }

    default void removeCertificatesFromTrustStore(List<String> aliases) {
        removeCertificate(aliases);
    }

    /**
     * @deprecated use {@link #addCertificateToTrustStore(X509Certificate, String, boolean)} instead
     */
    @Deprecated
    default boolean addCertificate(X509Certificate certificate, String alias, boolean overwrite) {
        return addCertificateToTrustStore(certificate, alias, overwrite);
    }

    /**
     * @deprecated use {@link #addCertificatesToTrustStore(List, boolean)} instead
     */
    @Deprecated
    default void addCertificate(List<CertificateEntrySpi> certificates, boolean overwrite) {
        addCertificatesToTrustStore(certificates, overwrite);
    }

    /**
     * @deprecated use {@link #removeCertificateFromTrustStore(String)} instead
     */
    @Deprecated
    default boolean removeCertificate(String alias) {
        return removeCertificateFromTrustStore(alias);
    }

    /**
     * @deprecated use {@link #removeCertificatesFromTrustStore(List)} instead
     */
    @Deprecated
    default void removeCertificate(List<String> aliases) {
        removeCertificatesFromTrustStore(aliases);
    }

    /**
     * Adds the given entries to the keystore under the specified aliases.
     *
     * @param sourceStore the keystore to read from
     * @param password the keystore password
     * @param aliases the aliases to copy
     * @return {@code true} if the keystore was changed, {@code false} otherwise
     */
    default boolean addKeyEntriesToKeystore(KeyStore sourceStore, String password, String... aliases) {
        throw new UnsupportedOperationException("Adding a key entry to the keystore is not supported by this crypto provider.");
    }

    /**
     * Removes the given entries from the keystore under the specified aliases.
     *
     * @param aliases the aliases to remove
     * @return {@code true} if the keystore was changed, {@code false} otherwise
     */
    default boolean removeKeyEntriesFromKeystore(String... aliases) {
        throw new UnsupportedOperationException("Removing a key entry from the keystore is not supported by this crypto provider.");
    }


    /**
     * Adds the given certificate to the keystore under the specified alias.
     *
     * @param certificate the certificate to add
     * @param alias       the alias under which the certificate is stored
     * @param overwrite   whether an existing entry with the same alias should be overwritten
     * @return {@code true} if the keystore was changed, {@code false} otherwise
     */
    default boolean addCertificateToKeyStore(X509Certificate certificate, String alias, boolean overwrite) {
        throw new UnsupportedOperationException("Adding a certificate to the keystore is not supported by this crypto provider.");
    }

    /**
     * Removes the certificate stored under the specified alias from the keystore.
     *
     * @param alias the alias of the certificate to remove
     * @return {@code true} if the keystore was changed, {@code false} otherwise
     */
    default boolean removeCertificateFromKeyStore(String alias) {
        throw new UnsupportedOperationException("Removing a certificate from the keystore is not supported by this crypto provider.");
    }

    String getIdentifier();

    void setDomain(DomainSpi domain);

    void init();

    /**
     * Replaces the current KeyStore with the provided one with validation of the configured security profiles against the new KeyStore.
     *
     * @param storeContent    the content of the new KeyStore
     * @param storeFileName   the file name of the new KeyStore
     * @param storePassword   the password of the new KeyStore
     */
    void replaceKeyStore(byte[] storeContent, String storeFileName, String storePassword);

    /**
     * Replaces the current KeyStore with the provided one, validates the configured security profiles against the new KeyStore and returns a list of issues.
     *
     * @param storeContent    the content of the new KeyStore
     * @param storeFileName   the file name of the new KeyStore
     * @param storePassword   the password of the new KeyStore
     * @return a list of validation issues found when validating the configured security profiles against the new KeyStore
     */
    List<ValidationIssueDTO> replaceKeyStoreAndGetIssues(byte[] storeContent, String storeFileName, String storePassword);

    /**
     * Replaces the current KeyStore with the provided one with validation of the configured security profiles against the new KeyStore.
     *
     * @param storeContentInfoSpi the content info of the new KeyStore
     */
    default void replaceKeyStore(KeyStoreContentInfoDTO storeContentInfoSpi) {
        replaceKeyStoreAndGetIssues(storeContentInfoSpi);
    }

    /**
     * Replaces the current KeyStore with the provided one, validates the configured security profiles against the new KeyStore and returns a list of issues.
     *
     * @param storeContentInfoSpi the content info of the new KeyStore
     * @return a list of validation issues found when validating the configured security profiles against the new KeyStore
     */
    default List<ValidationIssueDTO> replaceKeyStoreAndGetIssues(KeyStoreContentInfoDTO storeContentInfoSpi) {
        return replaceKeyStoreAndGetIssues(storeContentInfoSpi.getContent(), storeContentInfoSpi.getFileName(), storeContentInfoSpi.getPassword());
    }

    /**
     * Loads the KeyStore specified by the location and password
     *
     * @param storeFileLocation the location of the key store file
     * @param storePassword  the password of the key store file
     */
    void replaceKeyStore(String storeFileLocation, String storePassword);

    /**
     * @deprecated use {@link #resetKeyStore()} instead
     */
    @Deprecated
    void refreshKeyStore();

    void resetKeyStore();

    void resetTrustStore();

    void resetSecurityProfiles();

    default boolean isTrustStoreChanged() {
        return false;
    }

    default boolean isKeyStoreChanged() {
        return false;
    }

    default void refreshTrustedLists() {
        // do nothing
    }
}
