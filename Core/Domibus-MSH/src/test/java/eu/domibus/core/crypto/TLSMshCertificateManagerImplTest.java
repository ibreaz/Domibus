package eu.domibus.core.crypto;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.crypto.NoKeyStoreContentInformationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.util.TLSMshTrustManager;
import org.apache.cxf.configuration.security.KeyStoreType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class TLSMshCertificateManagerImplTest {

    @InjectMocks
    TLSMshCertificateManagerImpl tlsMshCertificateManager;

    @Mock
    private CertificateService certificateService;

    @Mock
    DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    private SignalService signalService;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomainService domainService;

    @Mock
    CertificateHelper certificateHelper;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomibusRawPropertyProvider domibusRawPropertyProvider;

    @Mock
    TLSMshCertificateManagerHelper tlsMshCertificateManagerHelper;

    @Mock
    TLSMshTrustManager tlsMshTrustManager;

    @Mock
    TLSMshTrustStorePersistenceInfoImpl tlsMshTruststorePersistenceInfo;

    @Mock
    TLSMshKeyStorePersistenceInfoImpl tlsMshKeystorePersistenceInfo;

    @Test
    @Disabled("EDELIVERY-16821")
    void replaceTrustStore(@Mock KeystorePersistenceInfo persistenceInfo,
            @Mock KeyStoreContentInfo contentInfo) {

        tlsMshCertificateManager.replaceTrustStore(contentInfo);
        verify(tlsMshCertificateManager).resetTLSTruststore();
        verify(certificateService).createOrReplaceStore(eq(contentInfo), any(KeystorePersistenceInfo.class));
    }

    @Test
    @Disabled("EDELIVERY-16821")
    void getTrustStoreEntries(@Mock KeystorePersistenceInfo persistenceInfo) {
        List<TrustStoreEntry> entries = new ArrayList<>();
        when(tlsMshCertificateManager.getPersistenceInfo()).thenReturn(persistenceInfo);
        when(certificateService.getStoreEntries(persistenceInfo)).thenReturn(entries);

        List<TrustStoreEntry> result = tlsMshCertificateManager.getTrustStoreEntries();

        assertEquals(entries, result);
        verify(certificateService).getStoreEntries(persistenceInfo);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    void getTrustStoreEntries_throwsExceptionForMissingTrustStore(@Mock KeystorePersistenceInfo persistenceInfo) {

        when(tlsMshCertificateManager.getPersistenceInfo()).thenReturn(persistenceInfo);

        when(certificateService.getStoreEntries(persistenceInfo)).thenThrow(new NoKeyStoreContentInformationException(""));

        assertEquals(new ArrayList<>(), tlsMshCertificateManager.getTrustStoreEntries());
    }

    @Test
    @Disabled("EDELIVERY-16821")
    void addCertificate(@Mock KeyStoreType trustStore, @Mock byte[] certificateData, @Mock KeystorePersistenceInfo persistenceInfo) {
        String alias = "mockalias";
        when(tlsMshCertificateManager.getPersistenceInfo()).thenReturn(persistenceInfo);
        when(certificateService.addCertificate(persistenceInfo, certificateData, alias, true)).thenReturn(true);

        boolean result = tlsMshCertificateManager.addCertificate(certificateData, alias);

        Assertions.assertTrue(result);
        verify(certificateService).addCertificate(persistenceInfo, certificateData, alias, true);
        verify(tlsMshCertificateManager).resetTLSTruststore();
    }

    @Test
    @Disabled("EDELIVERY-16821")
    void removeCertificate(@Mock KeyStoreType trustStore, @Mock KeystorePersistenceInfo persistenceInfo) {
        String alias = "mockalias";
        when(tlsMshCertificateManager.getPersistenceInfo()).thenReturn(persistenceInfo);
        when(certificateService.removeCertificate(persistenceInfo, alias)).thenReturn(true);

        boolean result = tlsMshCertificateManager.removeCertificate(alias);

        Assertions.assertTrue(result);
        verify(certificateService).removeCertificate(persistenceInfo, alias);
        verify(tlsMshCertificateManager).resetTLSTruststore();
    }


    @Test
    void resetCacheTLSTruststore(@Mock Domain domain) {

        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        tlsMshCertificateManager.resetTLSTruststore();
        verify(signalService).signalTLSTrustStoreUpdate(domain);
    }
}
