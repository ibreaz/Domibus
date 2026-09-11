package eu.domibus.ext.delegate.services.truststore;

import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.StoreEntryDTO;
import eu.domibus.ext.services.TrustStoreExtService;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.List;

/**
 * @author Soumya Chandran
 * @since 5.1
 */
@Service
public class TrustStoreServiceDelegate implements TrustStoreExtService {

    private final MultiDomainCryptoService multiDomainCertificateProvider;

    private final DomainContextProvider domainProvider;

    private final CertificateService certificateService;

    private final DomibusExtMapper domibusExtMapper;


    public TrustStoreServiceDelegate(MultiDomainCryptoService multiDomainCertificateProvider,
                                     DomainContextProvider domainProvider, CertificateService certificateService,
                                     DomibusExtMapper domibusExtMapper) {
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainProvider = domainProvider;
        this.certificateService = certificateService;
        this.domibusExtMapper = domibusExtMapper;
    }


    @Override
    public KeyStoreContentInfoDTO downloadTruststoreContent() {
        KeyStoreContentInfo content = multiDomainCertificateProvider.getTrustStoreContent(domainProvider.getCurrentDomain());
        return domibusExtMapper.keyStoreContentInfoToKeyStoreContentInfoDTO(content);
    }

    @Override
    public List<StoreEntryDTO> getTrustStoreEntries() {
        List<StoreEntry> trustStoreEntries = multiDomainCertificateProvider.getTrustStoreEntries(domainProvider.getCurrentDomain());
        return domibusExtMapper.storeEntriesToStoreEntriesDTO(trustStoreEntries);
    }

    @Override
    public void uploadTruststoreFile(KeyStoreContentInfoDTO contentInfoDTO) {
        Domain currentDomain = domainProvider.getCurrentDomain();
        KeyStoreContentInfo storeContentInfo = domibusExtMapper.keyStoreContentInfoDTOToKeyStoreContentInfo(contentInfoDTO);
        multiDomainCertificateProvider.replaceTrustStore(currentDomain, storeContentInfo);
    }

    @Override
    public void addCertificate(byte[] certificateFile, String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();
        X509Certificate cert = certificateService.loadCertificate(certificateFile);
        boolean added = multiDomainCertificateProvider.addCertificateToTrustStore(currentDomain, cert, alias, true);
        if (!added) {
            throw new SameResourceCryptoException(alias, null,
                    "Certificate [" + alias + "] was not added to the Domibus TrustStore most probably because it already contains the same certificate.");
        }
    }

    @Override
    public void removeCertificate(String alias) throws RequestValidationException {
        Domain currentDomain = domainProvider.getCurrentDomain();
        boolean removed = multiDomainCertificateProvider.removeCertificateFromTrustStore(currentDomain, alias);
        if (!removed) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_009,
                    "Certificate [" + alias + "] was not removed from the Domibus TrustStore because it does not exist.");
        }
    }

    @Override
    public String getStoreFileExtension() {
        return multiDomainCertificateProvider.getTrustStoreFileExtension();
    }
}

