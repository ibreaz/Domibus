package eu.domibus.ext.delegate.services.keystore;

import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.TrustStoreDTO;
import eu.domibus.ext.services.KeyStoreExtService;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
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

    private final DomibusExtMapper domibusExtMapper;

    public KeyStoreServiceDelegate(MultiDomainCryptoService multiDomainCertificateProvider,
                                   DomainContextProvider domainProvider, CertificateService certificateService,
                                   DomibusExtMapper domibusExtMapper) {
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainProvider = domainProvider;
        this.certificateService = certificateService;
        this.domibusExtMapper = domibusExtMapper;
    }

    @Override
    public KeyStoreContentInfoDTO downloadKeystoreContent() {
        KeyStoreContentInfo content = multiDomainCertificateProvider.getKeyStoreContent(domainProvider.getCurrentDomain());
        return domibusExtMapper.keyStoreContentInfoToKeyStoreContentInfoDTO(content);
    }

    @Override
    public List<TrustStoreDTO> getKeyStoreEntries() {
        List<TrustStoreEntry> keyStoreEntries = multiDomainCertificateProvider.getKeyStoreEntries(domainProvider.getCurrentDomain());
        return domibusExtMapper.trustStoreEntriesToTrustStoresDTO(keyStoreEntries);
    }

    @Override
    public void uploadKeystoreFile(KeyStoreContentInfoDTO contentInfoDTO) {
        Domain currentDomain = domainProvider.getCurrentDomain();
        KeyStoreContentInfo storeContentInfo = domibusExtMapper.keyStoreContentInfoDTOToKeyStoreContentInfo(contentInfoDTO);
        multiDomainCertificateProvider.replaceKeyStore(currentDomain, storeContentInfo);
    }

    @Override
    public void addCertificate(byte[] certificateFile, String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();
        X509Certificate cert = certificateService.loadCertificate(certificateFile);
        boolean added = multiDomainCertificateProvider.addCertificateToKeyStore(currentDomain, cert, alias, true);
        if (!added) {
            throw new SameResourceCryptoException(alias, null,
                    "Certificate [" + alias + "] was not added to the Domibus KeyStore most probably because it already contains the same certificate.");
        }
    }

    @Override
    public void removeCertificate(String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();
        boolean removed = multiDomainCertificateProvider.removeCertificateFromKeyStore(currentDomain, alias);
        if (!removed) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_009,
                    "Certificate [" + alias + "] was not removed from the Domibus KeyStore because it does not exist.");
        }
    }

    @Override
    public String getStoreFileExtension() {
        return multiDomainCertificateProvider.getKeyStoreFileExtension();
    }
}
