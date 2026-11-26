package eu.domibus.ext.delegate.services.keystore;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.*;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.StoreEntryDTO;
import eu.domibus.ext.services.KeyStoreExtService;
import org.springframework.stereotype.Service;

import java.security.KeyStore;
import java.security.Provider;
import java.util.List;

/**
 * Delegate for the keystore public Java API: download, list, upload, add and remove certificates.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Service
public class KeyStoreServiceDelegate implements KeyStoreExtService {

    private final MultiDomainCryptoService multiDomainCertificateProvider;

    private final DomainContextProvider domainProvider;

    private final CertificateService certificateService;

    private final CertificateHelper certificateHelper;

    private final DomibusExtMapper domibusExtMapper;

    private final KeystorePersistenceService keystorePersistenceService;

    private final SecurityProviderService securityProviderService;

    /** Configures public keystore operations with the application provider-selection policy. */
    public KeyStoreServiceDelegate(MultiDomainCryptoService multiDomainCertificateProvider,
                                   DomainContextProvider domainProvider,
                                   CertificateService certificateService,
                                   CertificateHelper certificateHelper,
                                   DomibusExtMapper domibusExtMapper,
                                   KeystorePersistenceService keystorePersistenceService,
                                   SecurityProviderService securityProviderService) {
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainProvider = domainProvider;
        this.certificateService = certificateService;
        this.certificateHelper = certificateHelper;
        this.domibusExtMapper = domibusExtMapper;
        this.keystorePersistenceService = keystorePersistenceService;
        this.securityProviderService = securityProviderService;
    }

    @Override
    public KeyStoreContentInfoDTO downloadKeystoreContent() {
        KeyStoreContentInfo content = multiDomainCertificateProvider.getKeyStoreContent(domainProvider.getCurrentDomain());
        return domibusExtMapper.keyStoreContentInfoToKeyStoreContentInfoDTO(content);
    }

    @Override
    public List<StoreEntryDTO> getKeyStoreEntries() {
        List<StoreEntry> keyStoreEntries = multiDomainCertificateProvider.getKeyStoreEntries(domainProvider.getCurrentDomain());
        return domibusExtMapper.storeEntriesToStoreEntriesDTO(keyStoreEntries);
    }

    @Override
    public void uploadKeystoreFile(KeyStoreContentInfoDTO contentInfoDTO) {
        Domain currentDomain = domainProvider.getCurrentDomain();
        KeyStoreContentInfo storeContentInfo = domibusExtMapper.keyStoreContentInfoDTOToKeyStoreContentInfo(contentInfoDTO);
        multiDomainCertificateProvider.replaceKeyStore(currentDomain, storeContentInfo);
    }

    @Override
    public void addEntry(byte[] certificateFile, String storeType, String password, String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();

        KeyStore destination = multiDomainCertificateProvider.getKeyStore(currentDomain);
        if (certificateService.containsAlias(destination, alias)) {
            throw new SameResourceCryptoException(alias, null,
                    "The entry under alias [" + alias + "] was not added to the Domibus KeyStore most probably because it already contains the same alias.");
        }

        KeyStore source = loadSourceKeyStore(certificateFile, storeType, password, alias);
        if (!certificateService.isKeyEntry(source, alias)) {
            throw new CryptoException("The entry under alias [" + alias + "] is either not a private key entry or is missing from the source keystore");
        }

        multiDomainCertificateProvider.addEntriesToKeyStore(currentDomain, source, password, alias);
    }

    /**
     * Loads the entry's source store with explicit BC only when the force option is
     * enabled; otherwise retains the existing default-provider and fallback path.
     */
    private KeyStore loadSourceKeyStore(byte[] certificateFile, String storeType, String password, String alias) {
        KeyStore source;
        try {
            if (securityProviderService.isBouncyCastleSelectionForced()) {
                Provider provider = securityProviderService.getProvider();
                source = certificateHelper.getNewKeystore(storeType, certificateFile, password, provider);
            } else {
                KeystorePersistenceInfo keyStorePersistenceInfo = keystorePersistenceService.getKeyStorePersistenceInfo();
                source = certificateHelper.getNewKeystore(storeType, certificateFile, password, keyStorePersistenceInfo::getPrivateKeyPasswords);
            }
        } catch (Exception e) {
            throw new CryptoException("Entry [" + alias + "] was not loaded because of an issue with the keystore or the entry itself.", e);
        }
        return source;
    }

    @Override
    public void removeEntry(String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();
        boolean removed = multiDomainCertificateProvider.removeEntriesFromKeyStore(currentDomain, alias);
        if (!removed) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_009,
                    "Entry [" + alias + "] was not removed from the Domibus KeyStore because it does not exist.");
        }
    }

    @Override
    public String getStoreFileExtension() {
        return multiDomainCertificateProvider.getKeyStoreFileExtension();
    }
}
