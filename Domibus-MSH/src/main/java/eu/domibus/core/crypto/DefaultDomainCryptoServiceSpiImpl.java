package eu.domibus.core.crypto;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainTaskExecutor;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pki.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.crypto.spi.*;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.util.SecurityUtilImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.wss4j.common.crypto.CryptoType;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.cryptacular.util.CertUtil;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_KEYSTORE_NAME;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_TRUSTSTORE_NAME;

/**
 * @author Cosmin Baciu
 * @since 4.0
 * <p>
 * Default authentication implementation of the SPI. Cxf-Merlin.
 */
@Component
@Scope(BeanDefinition.SCOPE_PROTOTYPE)
@Qualifier(AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI)
public class DefaultDomainCryptoServiceSpiImpl extends Merlin implements DomainCryptoServiceSpi {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DefaultDomainCryptoServiceSpiImpl.class);

    protected Domain domain;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    protected final CertificateService certificateService;

    protected final SignalService signalService;

    protected final DomibusCoreMapper coreMapper;

    protected final DomainTaskExecutor domainTaskExecutor;

    private final CertificateHelper certificateHelper;

    protected final SecurityUtilImpl securityUtil;

    private final KeystorePersistenceService keystorePersistenceService;

    private final FileServiceUtil fileServiceUtil;

    private final ObjectProvider<DomibusCryptoType> domibusCryptoTypes;

    private final PartyService partyService;

    public DefaultDomainCryptoServiceSpiImpl(DomibusPropertyProvider domibusPropertyProvider,
                                             CertificateService certificateService,
                                             SignalService signalService,
                                             DomibusCoreMapper coreMapper,
                                             DomainTaskExecutor domainTaskExecutor,
                                             CertificateHelper certificateHelper,
                                             SecurityUtilImpl securityUtil,
                                             KeystorePersistenceService keystorePersistenceService,
                                             FileServiceUtil fileServiceUtil,
                                             ObjectProvider<DomibusCryptoType> domibusCryptoTypes,
                                             PartyService partyService) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.certificateService = certificateService;
        this.signalService = signalService;
        this.coreMapper = coreMapper;
        this.domainTaskExecutor = domainTaskExecutor;
        this.certificateHelper = certificateHelper;
        this.securityUtil = securityUtil;
        this.keystorePersistenceService = keystorePersistenceService;
        this.fileServiceUtil = fileServiceUtil;
        this.domibusCryptoTypes = domibusCryptoTypes;
        this.partyService = partyService;
    }

    public void init() {
        LOG.debug("Initializing the certificate provider for domain [{}]", domain);

        try {
            initTrustStore();
        } catch (Exception ex) {
            LOG.error("Exception while trying to initialize the domibus truststore", ex);
        }
        try {
            initKeyStore();
        } catch (Exception ex) {
            LOG.error("Exception while trying to initialize the domibus keystore", ex);
        }

        LOG.trace("Security provider for keystore: [{}]", this.getKeyStore() == null ? null : this.getKeyStore().getProvider());
        LOG.trace("Security provider for truststore: [{}]", this.getTrustStore() == null ? null : this.getTrustStore().getProvider());
        LOG.debug("Finished initializing the certificate provider for domain [{}]", domain);
    }

    @Override
    public X509Certificate getCertificateFromKeyStore(String alias) throws KeyStoreException {
        return (X509Certificate) getKeyStore().getCertificate(alias);
    }

    @Override
    public X509Certificate getCertificateFromTrustStore(String alias) throws KeyStoreException {
        return (X509Certificate) getTrustStore().getCertificate(alias);
    }

    @Override
    public String getPrivateKeyPassword(String alias) {
        return domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD);
    }

    @Override
    public synchronized void refreshTrustStore() {
        reloadTrustStore();
    }

    @Override
    public synchronized void refreshKeyStore() {
        reloadKeyStore();
    }

    @Override
    public void resetKeyStore() {
        reloadKeyStore();
    }

    @Override
    public void resetTrustStore() {
        reloadTrustStore();
    }

    @Override
    public boolean isTrustStoreChanged() {
        return certificateService.isStoreChangedOnDisk(getTrustStore(), keystorePersistenceService.getTrustStorePersistenceInfo());
    }

    @Override
    public boolean isKeyStoreChanged() {
        return certificateService.isStoreChangedOnDisk(getKeyStore(), keystorePersistenceService.getKeyStorePersistenceInfo());
    }

    @Override
    public synchronized void replaceTrustStore(byte[] storeContent, String storeFileName, String storePassword) throws CryptoSpiException {
        replaceStore(storeContent, storeFileName, storePassword, DOMIBUS_TRUSTSTORE_NAME,
                keystorePersistenceService::getTrustStorePersistenceInfo, this::reloadTrustStore, this::getTrustStore);
    }

    @Override
    public synchronized void replaceKeyStore(byte[] storeContent, String storeFileName, String storePassword) throws CryptoSpiException {
        replaceStore(storeContent, storeFileName, storePassword, DOMIBUS_KEYSTORE_NAME,
                keystorePersistenceService::getKeyStorePersistenceInfo, this::reloadKeyStore, this::getKeyStore);
    }

    @Override
    public synchronized void replaceTrustStore(String storeFileLocation, String storePassword) throws CryptoSpiException {
        Path path = Paths.get(storeFileLocation);
        String storeName = path.getFileName().toString();
        byte[] storeContent = getContentFromFile(storeFileLocation);
        replaceTrustStore(storeContent, storeName, storePassword);
    }

    @Override
    public synchronized void replaceKeyStore(String storeFileLocation, String storePassword) {
        Path path = Paths.get(storeFileLocation);
        String storeName = path.getFileName().toString();
        byte[] storeContent = getContentFromFile(storeFileLocation);
        replaceKeyStore(storeContent, storeName, storePassword);
    }

    @Override
    public boolean isCertificateChainValid(String alias) throws DomibusCertificateSpiException {
        LOG.debug("Checking certificate validation for [{}]", alias);
        KeyStore trustStore = getTrustStore();
        return certificateService.isCertificateChainValid(trustStore, alias);
    }

    @Override
    public synchronized boolean addCertificate(X509Certificate certificate, String alias, boolean overwrite) {
        List<CertificateEntry> certificates = Arrays.asList(new CertificateEntry(alias, certificate));
        return addCertificates(overwrite, certificates);
    }

    @Override
    public synchronized void addCertificate(List<CertificateEntrySpi> certs, boolean overwrite) {
        List<CertificateEntry> certificates = certs.stream().map(el -> new CertificateEntry(el.getAlias(), el.getCertificate())).collect(Collectors.toList());
        addCertificates(overwrite, certificates);
    }

    @Override
    public synchronized boolean removeCertificate(String alias) {
        List<String> aliases = Collections.singletonList(alias);
        return removeCertificates(aliases);
    }

    @Override
    public synchronized void removeCertificate(List<String> aliases) {
        removeCertificates(aliases);
    }

    @Override
    public String getIdentifier() {
        return AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI;
    }

    @Override
    public void setDomain(DomainSpi domain) {
        this.domain = coreMapper.domainSpiToDomain(domain);
    }

    protected boolean addCertificates(boolean overwrite, List<CertificateEntry> certificates) {
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
        boolean added = certificateService.addCertificates(persistenceInfo, certificates, overwrite);

        KeyStore diskStore = certificateService.getStore(persistenceInfo);
        boolean identical = securityUtil.areKeystoresIdentical(getTrustStore(), diskStore);
        if (!identical) {
            resetTrustStore();
        }
        return added;
    }

    protected boolean removeCertificates(List<String> aliases) {
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
        boolean removed = certificateService.removeCertificates(persistenceInfo, aliases);

        KeyStore diskStore = certificateService.getStore(persistenceInfo);
        boolean identical = securityUtil.areKeystoresIdentical(getTrustStore(), diskStore);
        if (!identical) {
            resetTrustStore();
        }
        return removed;
    }

    protected synchronized void replaceStore(byte[] storeContent, String storeFileName, String storePassword, String storeName,
                                             Supplier<KeystorePersistenceInfo> persistenceInfoGetter, Runnable storeReloader,
                                             Supplier<KeyStore> storeGetter) throws CryptoSpiException {
        KeyStoreContentInfo storeContentInfo = certificateHelper.createStoreContentInfo(storeName, storeFileName, storeContent, storePassword);
        KeyStore newStore = certificateService.loadStore(storeContentInfo);

        try {
            KeyStore currentStore = storeGetter.get();
            if (securityUtil.areKeystoresIdentical(newStore, currentStore)) {
                throw new SameResourceCryptoSpiException(storeName, storeFileName,
                        String.format("Current store [%s] was not replaced with the content of the file [%s] because they are identical.", storeName, storeFileName));
            }
            LOG.info("Preparing to replace the current store [{}] having entries [{}] with entries [{}].",
                    storeName, certificateService.getStoreEntries(currentStore), certificateService.getStoreEntries(newStore));
        } catch (SameResourceCryptoSpiException sre) {
            throw sre;
        } catch (Exception ex) {
            LOG.warn("Could not retrieve the disk store, so no comparing them.", ex);
            LOG.info("Setting the store [{}] with entries [{}].", storeName, certificateService.getStoreEntries(newStore));
        }

        try {
            KeystorePersistenceInfo persistenceInfo = persistenceInfoGetter.get();
            certificateService.replaceStore(storeContentInfo, persistenceInfo, false);
        } catch (CryptoException ex) {
            throw new CryptoSpiException(String.format("Error while replacing the store [%s] with content of the file named [%s].", storeName, storeFileName), ex);
        }

        LOG.debug("Store [{}] successfully replaced with entries [{}].", storeName, certificateService.getStoreEntries(newStore));
        storeReloader.run();
    }

    private byte[] getContentFromFile(String location) {
        try {
            return fileServiceUtil.getContentFromFile(location);
        } catch (IOException e) {
            throw new DomibusCertificateException("Could not read store from [" + location + "]");
        }
    }

    protected void initTrustStore() {
        initStore(DOMIBUS_TRUSTSTORE_NAME, this::loadTrustStoreProperties, keystorePersistenceService::getTrustStorePersistenceInfo,
                super::setTrustStore);
    }

    protected void loadTrustStoreProperties() {
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
        loadStoreProperties(persistenceInfo, this::loadTrustStorePropertiesForMerlin);
    }

    protected void loadTrustStorePropertiesForMerlin(KeystorePersistenceInfo persistenceInfo) {
        try {
            super.loadProperties(getTrustStoreProperties(persistenceInfo.getType(), persistenceInfo.getPassword()),
                    Merlin.class.getClassLoader(), null);
        } catch (WSSecurityException | IOException e) {
            throw new CryptoException(DomibusCoreErrorCode.DOM_001, "Error occurred when loading the properties of TrustStore: " + e.getMessage(), e);
        }
    }

    protected void loadStoreProperties(KeystorePersistenceInfo persistenceInfo, Consumer<KeystorePersistenceInfo> storePropertiesLoader) {
        final String trustStoreType = persistenceInfo.getType();
        final String trustStorePassword = persistenceInfo.getPassword();

        if (StringUtils.isAnyEmpty(trustStoreType, trustStorePassword)) {
            String message = String.format("One of the [%s] property values is null for domain [%s]: Type=[%s], Password",
                    persistenceInfo.getName(), domain, trustStoreType);
            LOG.error(message);
            throw new ConfigurationException(message);
        }

        storePropertiesLoader.accept(persistenceInfo);
    }

    protected void initKeyStore() {
        initStore(DOMIBUS_KEYSTORE_NAME, this::loadKeyStoreProperties, keystorePersistenceService::getKeyStorePersistenceInfo,
                super::setKeyStore);
    }

    protected void initStore(String storeName, Runnable propertiesLoader, Supplier<KeystorePersistenceInfo> persistenceInfoGetter,
                             Consumer<KeyStore> merlinStoreSetter) {
        LOG.debug("Initializing the [{}] certificate provider for domain [{}]", storeName, domain);

        domainTaskExecutor.submit(() -> {
            propertiesLoader.run();

            KeyStore store = certificateService.getStore(persistenceInfoGetter.get());
            merlinStoreSetter.accept(store);
        }, domain);

        LOG.debug("Finished initializing the [{}] certificate provider for domain [{}]", storeName, domain);
    }

    protected void loadKeyStoreProperties() {
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getKeyStorePersistenceInfo();
        loadStoreProperties(persistenceInfo, this::loadKeyStorePropertiesForMerlin);
    }

    protected void loadKeyStorePropertiesForMerlin(KeystorePersistenceInfo persistenceInfo) {
        final String privateKeyAlias = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);
        try {
            super.loadProperties(getKeyStoreProperties(privateKeyAlias, persistenceInfo.getType(), persistenceInfo.getPassword()),
                    Merlin.class.getClassLoader(), null);
        } catch (WSSecurityException | IOException e) {
            throw new CryptoException(DomibusCoreErrorCode.DOM_001, "Error occurred when loading the properties of keystore: " + e.getMessage(), e);
        }
    }

    protected Properties getKeyStoreProperties(String alias, String keystoreType, String keystorePassword) {
        if (StringUtils.isAnyEmpty(keystoreType, keystorePassword, alias)) {
            LOG.error("One of the keystore property values is null for domain [{}]: keystoreType=[{}], keystorePassword, privateKeyAlias=[{}]",
                    domain, keystoreType, alias);
            throw new ConfigurationException("Error while trying to load the keystore properties for domain " + domain);
        }

        Properties result = new Properties();
        result.setProperty(Merlin.PREFIX + Merlin.KEYSTORE_TYPE, keystoreType);
        final String keyStorePasswordProperty = Merlin.PREFIX + Merlin.KEYSTORE_PASSWORD; //NOSONAR
        result.setProperty(keyStorePasswordProperty, keystorePassword);
        result.setProperty(Merlin.PREFIX + Merlin.KEYSTORE_ALIAS, alias);

        Properties logProperties = new Properties();
        logProperties.putAll(result);
        logProperties.remove(keyStorePasswordProperty);
        LOG.debug("Keystore properties for domain [{}] are [{}]", domain, logProperties);

        return result;
    }

    protected Properties getTrustStoreProperties(String trustStoreType, String trustStorePassword) {
        if (StringUtils.isAnyEmpty(trustStoreType, trustStorePassword)) {
            LOG.error("One of the truststore property values is null for domain [{}]: trustStoreType=[{}], trustStorePassword",
                    domain, trustStoreType);
            throw new ConfigurationException("Error while trying to load the truststore properties for domain " + domain);
        }

        Properties result = new Properties();
        result.setProperty(Merlin.PREFIX + Merlin.TRUSTSTORE_TYPE, trustStoreType);
        final String trustStorePasswordProperty = Merlin.PREFIX + Merlin.TRUSTSTORE_PASSWORD; //NOSONAR
        result.setProperty(trustStorePasswordProperty, trustStorePassword);
        result.setProperty(Merlin.PREFIX + Merlin.LOAD_CA_CERTS, "false");

        Properties logProperties = new Properties();
        logProperties.putAll(result);
        logProperties.remove(trustStorePasswordProperty);
        LOG.debug("Truststore properties for domain [{}] are [{}]", domain, logProperties);

        return result;
    }

    private synchronized void reloadKeyStore() throws CryptoSpiException {
        reloadStore(keystorePersistenceService::getKeyStorePersistenceInfo, this::getKeyStore, this::loadKeyStoreProperties,
                super::setKeyStore, signalService::signalKeyStoreUpdate);
    }

    private synchronized void reloadTrustStore() throws CryptoSpiException {
        reloadStore(keystorePersistenceService::getTrustStorePersistenceInfo, this::getTrustStore, this::loadTrustStoreProperties,
                super::setTrustStore, signalService::signalTrustStoreUpdate);
    }

    private synchronized void reloadStore(Supplier<KeystorePersistenceInfo> persistenceGetter,
                                          Supplier<KeyStore> storeGetter,
                                          Runnable storePropertiesLoader,
                                          Consumer<KeyStore> storeSetter,
                                          Consumer<Domain> signaller) throws CryptoSpiException {
        KeystorePersistenceInfo persistenceInfo = persistenceGetter.get();
        String storeLocation = persistenceInfo.getFileLocation();
        try {
            final KeyStore newStore = certificateService.getStore(persistenceInfo);
            String storeName = persistenceInfo.getName();

            try {
                KeyStore currentStore = storeGetter.get();
                if (securityUtil.areKeystoresIdentical(currentStore, newStore)) {
                    LOG.info("[{}] on disk and in memory are identical, so no reloading.", storeName);
                    return;
                }

                LOG.info("Replacing the current [{}] with entries [{}] with the one from the file [{}] with entries [{}] on domain [{}].",
                        storeName, certificateService.getStoreEntries(currentStore), storeLocation, certificateService.getStoreEntries(newStore), domain);
            } catch (Exception ex) {
                LOG.warn("Could not retrieve the current store named [{}].", storeName, ex);
                LOG.info("Replacing the [{}] with the one from the file [{}] with entries [{}] on domain [{}].",
                        storeName, storeLocation, certificateService.getStoreEntries(newStore), domain);
            }
            storePropertiesLoader.run();
            storeSetter.accept(newStore);
            super.clearCache();

            signaller.accept(domain);
        } catch (CryptoException ex) {
            throw new CryptoSpiException("Error while replacing the keystore from file " + storeLocation, ex);
        }
    }

    @Override
    public X509Certificate[] getX509Certificates(CryptoType cryptoType) throws WSSecurityException {
        LOG.debug("Getting the X509 certificates for crypto type [{}]", domibusCryptoTypes.getObject(cryptoType).asString());

        X509Certificate[] certificates = super.getX509Certificates(cryptoType);

        if (ArrayUtils.isNotEmpty(certificates) && certificates[0] != null) {
            Boolean encryptionCertificatesPrintingEnabled = domibusPropertyProvider.getBooleanProperty(DOMIBUS_LOGGING_REMOTE_CERTIFICATES_PRINT);
            if (encryptionCertificatesPrintingEnabled) {
                if (isRemoteCertificate(certificates[0], cryptoType)) {
                    logRemoteCertificate(Optional.of(certificates[0]));
                }
            }
        }

        return certificates;
    }

    private boolean isRemoteCertificate(X509Certificate certificate, CryptoType cryptoType) throws WSSecurityException {
        if (certificate == null) {
            LOG.trace("Cannot verify whether the certificate is remote because it is undefined");
            return false;
        }

        if (cryptoType == null) {
            LOG.trace("Cannot verify whether the certificate is remote because the provided crypto type is undefined");
            return false;
        }

        String localPartyName = partyService.getGatewayParty().getName();
        String alias = CertUtil.subjectCN(certificate);

        // The certificate of the remote receiver is used on the sender to encrypt (CryptoType of type ALIAS) while
        // the certificate of the remote sender is used on the receiver to verify trust (CryptoType of type SKI_BYTES)
        return (cryptoType.getType() == CryptoType.TYPE.ALIAS || cryptoType.getType() == CryptoType.TYPE.SKI_BYTES)
                && !StringUtils.equalsIgnoreCase(localPartyName, alias);
    }

    private void logRemoteCertificate(Optional<X509Certificate> certificate) {
        logCertificate(certificate, "Found the certificate of the remote entity used during the encryption or the trust verification phase having alias [{}]");
    }

    @Override
    public PrivateKey getPrivateKey(String identifier, String password) throws WSSecurityException {
        LOG.debug("Getting the private key for identifier [{}]", identifier);

        Boolean signingCertificatesPrintingEnabled = domibusPropertyProvider.getBooleanProperty(DOMIBUS_LOGGING_LOCAL_CERTIFICATES_PRINT);
        if (signingCertificatesPrintingEnabled) {
            Optional<X509Certificate> certificate = Optional.empty();
            try {
                certificate = Optional.ofNullable(getCertificateFromKeyStore(identifier));
            } catch (KeyStoreException e) {
                LOG.error("Could not retrieve from the keystore the certificate corresponding to the private key using the identifier [{}]", identifier);
            }
            logLocalCertificate(certificate);
        }

        return super.getPrivateKey(identifier, password);
    }

    private void logLocalCertificate(Optional<X509Certificate> certificate) {
        logCertificate(certificate, "Found the certificate of the local entity corresponding to the private key used during the signing or the decryption phase having alias [{}]");
    }

    private void logCertificate(Optional<X509Certificate> certificate, String message) {
        if (!certificate.isPresent()) {
            LOG.info("Not logging any details because the certificate is absent");
            return;
        }

        X509Certificate x509Certificate = certificate.get();
        LOG.info(message, CertUtil.subjectCN(x509Certificate));

        // Print all certificate details in DEBUG mode
        LOG.debug("Certificate details: [{}]", x509Certificate);

        String fingerprint = certificateService.extractFingerprints(x509Certificate);
        LOG.info("Certificate details of most interest: Fingerprint=[{}], Subject=[{}], Validity=[From: {}, To: {}], Issuer=[{}], SerialNumber=[{}]",
                fingerprint,
                x509Certificate.getSubjectDN(),
                x509Certificate.getNotBefore(),
                x509Certificate.getNotBefore(),
                x509Certificate.getIssuerDN(),
                x509Certificate.getSerialNumber());
    }
}