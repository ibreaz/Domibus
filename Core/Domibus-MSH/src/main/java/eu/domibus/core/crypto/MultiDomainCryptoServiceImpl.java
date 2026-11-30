package eu.domibus.core.crypto;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.crypto.DomibusCryptoType;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.*;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.core.cache.DomibusCacheKey;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.crypto.api.DomainCryptoService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.CryptoType;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import javax.security.auth.callback.CallbackHandler;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * @author Cosmin Baciu
 * @since 4.0
 */
@Service
public class MultiDomainCryptoServiceImpl implements MultiDomainCryptoService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MultiDomainCryptoServiceImpl.class);

    public static final String DOMIBUS_TRUSTSTORE_NAME = "domibus.truststore";
    public static final String DOMIBUS_KEYSTORE_NAME = "domibus.keystore";
    public static final String CERT_VALIDATION_BY_ALIAS = "certValidationByAlias";

    protected volatile Map<Domain, DomainCryptoService> domainCertificateProviderMap = new HashMap<>();

    protected final DomainCryptoServiceFactory domainCryptoServiceFactory;

    protected DomibusLocalCacheService domibusLocalCacheService;

    protected CertificateHelper certificateHelper;

    protected CertificateService certificateService;

    protected final DomainService domainService;

    private final DomainContextProvider domainContextProvider;

    private final ObjectProvider<DomibusCryptoType> domibusCryptoTypes;

    private final DomibusCacheService domibusCacheService;

    public MultiDomainCryptoServiceImpl(DomainCryptoServiceFactory domainCryptoServiceFactory,
                                        DomibusLocalCacheService domibusLocalCacheService,
                                        CertificateHelper certificateHelper,
                                        CertificateService certificateService,
                                        DomainService domainService,
                                        DomainContextProvider domainContextProvider,
                                        ObjectProvider<DomibusCryptoType> domibusCryptoTypes,
                                        DomibusCacheService domibusCacheService) {
        this.domainCryptoServiceFactory = domainCryptoServiceFactory;
        this.domibusLocalCacheService = domibusLocalCacheService;
        this.certificateHelper = certificateHelper;
        this.certificateService = certificateService;
        this.domainService = domainService;
        this.domainContextProvider = domainContextProvider;
        this.domibusCryptoTypes = domibusCryptoTypes;
        this.domibusCacheService = domibusCacheService;
    }

    @Override
    public X509Certificate[] getX509Certificates(Domain domain, CryptoType cryptoType) throws WSSecurityException {
        LOG.debug("Get certificates for domain [{}] and cryptoType [{}]", domain,
                domibusCryptoTypes.getObject(cryptoType).asString());
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getX509Certificates(cryptoType);
    }

    @Override
    public String getX509Identifier(Domain domain, X509Certificate cert) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getX509Identifier(cert);
    }

    @Override
    public PrivateKey getPrivateKey(Domain domain, X509Certificate certificate, CallbackHandler callbackHandler) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getPrivateKey(certificate, callbackHandler);
    }

    @Override
    public PrivateKey getPrivateKey(Domain domain, PublicKey publicKey, CallbackHandler callbackHandler) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getPrivateKey(publicKey, callbackHandler);
    }

    @Override
    public PrivateKey getPrivateKey(Domain domain, String identifier, String password) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getPrivateKey(identifier, password);
    }

    @Override
    public void verifyTrust(Domain domain, X509Certificate[] certs, boolean enableRevocation, Collection<Pattern> subjectCertConstraints, Collection<Pattern> issuerCertConstraints) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.verifyTrust(certs, enableRevocation, subjectCertConstraints, issuerCertConstraints);
    }

    @Override
    public void verifyTrust(Domain domain, PublicKey publicKey) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.verifyTrust(publicKey);
    }

    @Override
    public String getDefaultX509Identifier(Domain domain) throws WSSecurityException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getDefaultX509Identifier();
    }

    @Override
    public String getPrivateKeyPassword(Domain domain, String privateKeyAlias) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getPrivateKeyPassword(privateKeyAlias);
    }

    @Override
    public void resetTrustStore(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.resetTrustStore();
    }

    @Override
    public void resetSecurityProfiles(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.resetSecurityProfiles();
    }

    @Override
    public boolean isTrustStoreChangedOnDisk(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.isTrustStoreChangedOnDisk();
    }

    @Override
    public boolean isKeyStoreChangedOnDisk(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.isKeyStoreChangedOnDisk();
    }

    @Override
    public String getTrustStoreFileExtension() {
        return certificateHelper.getStoreFileExtension(getTrustStorePersistenceInfo(domainContextProvider.getCurrentDomain()).getType());
    }

    @Override
    public String getKeyStoreFileExtension() {
        return certificateHelper.getStoreFileExtension(getKeyStorePersistenceInfo(domainContextProvider.getCurrentDomain()).getType());
    }

    @Override
    public void replaceTrustStore(Domain domain, KeyStoreContentInfo storeInfo) {
        replaceStore(domain, storeInfo, (domainCertificateProvider) -> domainCertificateProvider.replaceTrustStore(storeInfo));
    }

    @Override
    public List<ValidationIssue> replaceKeyStore(Domain domain, KeyStoreContentInfo storeInfo) {
        return replaceStore(domain, storeInfo, (domainCertificateProvider) -> domainCertificateProvider.replaceKeyStore(storeInfo));
    }

    @Override
    public KeyStore getKeyStore(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getKeyStore();
    }

    @Override
    public KeyStore getTrustStore(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getTrustStore();
    }

    @Override
    public Crypto getCrypto(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getCrypto();
    }

    /**
     * Validates the certificate chain of the truststore alias and caches the result for the certificate the alias
     * holds at that moment. When the certificate is replaced under the same alias, for example by dynamic discovery
     * after a renewal, the new certificate is validated itself and the result of the previous one is not reused.
     * This holds on every cluster node, without evicting the cache when the truststore changes.
     */
    @Override
    public boolean isCertificateChainValid(Domain domain, String alias) throws DomibusCertificateException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        final String certificateFingerprint = getTruststoreCertificateFingerprint(domainCertificateProvider, alias);
        DomibusCacheKey.CertificateValidation cacheKey =
                new DomibusCacheKey.CertificateValidation(domain.getCode(), alias, certificateFingerprint);
        return domibusCacheService.getCertificateValidationResult(cacheKey, () -> domainCertificateProvider.isCertificateChainValid(alias));
    }

    /**
     * Returns the SHA-256 fingerprint of the certificate that the truststore holds under the alias, or null when
     * the alias holds no certificate; the validation itself then reports the missing alias.
     */
    private String getTruststoreCertificateFingerprint(DomainCryptoService domainCertificateProvider, String alias) {
        final X509Certificate certificate;
        try {
            certificate = domainCertificateProvider.getCertificateFromTrustStore(alias);
        } catch (KeyStoreException e) {
            throw new DomibusCertificateException("Could not read the certificate [" + alias + "] from the truststore", e);
        }
        if (certificate == null) {
            LOG.debug("The truststore holds no certificate under alias [{}]: the validation result has no certificate fingerprint", alias);
            return null;
        }
        return certificateService.extractFingerprints(certificate);
    }

    @Override
    public X509Certificate getCertificateFromKeystore(Domain domain, String alias) throws KeyStoreException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getCertificateFromKeyStore(alias);
    }

    @Override
    public boolean addCertificateToTrustStore(Domain domain, X509Certificate certificate, String alias, boolean overwrite) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.addCertificateToTrustStore(certificate, alias, overwrite);
    }

    @Override
    public void addCertificatesToTrustStore(Domain domain, List<CertificateEntry> certificates, boolean overwrite) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.addCertificatesToTrustStore(certificates, overwrite);
    }

    @Override
    public X509Certificate getCertificateFromTruststore(Domain domain, String alias) throws KeyStoreException {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getCertificateFromTrustStore(alias);
    }

    @Override
    public boolean removeCertificateFromTrustStore(Domain domain, String alias) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.removeCertificateFromTrustStore(alias);
    }

    @Override
    public void removeCertificatesFromTrustStore(Domain domain, List<String> aliases) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.removeCertificatesFromTrustStore(aliases);
    }

    @Override
    public boolean addEntriesToKeyStore(Domain domain, KeyStore source, String password, String... aliases) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.addEntriesToKeyStore(source, password, aliases);
    }

    @Override
    public boolean removeEntriesFromKeyStore(Domain domain, String... aliases) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.removeEntriesFromKeyStore(aliases);
    }

    @Override
    public boolean addCertificateToKeyStore(Domain domain, X509Certificate certificate, String alias, boolean overwrite) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.addCertificateToKeyStore(certificate, alias, overwrite);
    }

    @Override
    public boolean removeCertificateFromKeyStore(Domain domain, String alias) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.removeCertificateFromKeyStore(alias);
    }

    @Override
    public void resetStores(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.resetStores();
    }

    @Override
    public void resetKeyStore(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.resetKeyStore();
    }

    @Override
    public List<StoreEntry> getKeyStoreEntries(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getKeyStoreEntries();
    }

    @Override
    public KeyStoreContentInfo getKeyStoreContent(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getKeyStoreContent();
    }

    @Override
    public KeystorePersistenceInfo getKeyStorePersistenceInfo(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getKeyStorePersistenceInfo();
    }

    @Override
    public List<StoreEntry> getTrustStoreEntries(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getTrustStoreEntries();
    }

    @Override
    public KeyStoreContentInfo getTrustStoreContent(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getTrustStoreContent();
    }

    @Override
    public KeystorePersistenceInfo getTrustStorePersistenceInfo(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        return domainCertificateProvider.getTrustStorePersistenceInfo();
    }

    @Override
    public void onDomainAdded(final Domain domain) {
        // nothing to do
    }

    @Override
    public void onDomainRemoved(Domain domain) {
        domainCertificateProviderMap.remove(domain);
    }

    @Override
    public void refreshTrustedLists(Domain domain) {
        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        domainCertificateProvider.refreshTrustedLists();
    }

    protected List<ValidationIssue> replaceStore(Domain domain, KeyStoreContentInfo storeInfo, Function<DomainCryptoService, List<ValidationIssue>> storeReplacer) {
        certificateHelper.validateStoreFileName(storeInfo.getFileName());
        if (StringUtils.isEmpty(storeInfo.getType())) {
            storeInfo.setType(certificateHelper.getStoreType(storeInfo.getFileName()));
        }

        final DomainCryptoService domainCertificateProvider = getDomainCertificateProvider(domain);
        List<ValidationIssue> issues = storeReplacer.apply(domainCertificateProvider);

        domibusLocalCacheService.clearCache(CERT_VALIDATION_BY_ALIAS);
        saveCertificateAndLogRevocation(domain);

        return issues;
    }

    protected DomainCryptoService getDomainCertificateProvider(Domain domain) {
        LOG.debug("Get domain CertificateProvider for domain [{}]", domain);
        if (domainCertificateProviderMap.get(domain) == null) {
            synchronized (domainCertificateProviderMap) {
                if (domainCertificateProviderMap.get(domain) == null) { //NOSONAR: double-check locking
                    LOG.debug("Creating domain CertificateProvider for domain [{}]", domain);
                    DomainCryptoService domainCertificateProvider = domainCryptoServiceFactory.domainCryptoService(domain);
                    domainCertificateProviderMap.put(domain, domainCertificateProvider);
                }
            }
        }
        return domainCertificateProviderMap.get(domain);
    }

    private void saveCertificateAndLogRevocation(Domain domain) {
        // trigger update certificate table
        final KeyStore trustStore = getTrustStore(domain);
        final KeyStore keyStore = getKeyStore(domain);
        certificateService.saveCertificateAndLogRevocation(trustStore, keyStore, () -> false);
    }

}
