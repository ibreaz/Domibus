package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.web.rest.error.ErrorHandlerService;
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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TruststoreResourceTest {

    @InjectMocks
    TruststoreResource truststoreResource;

    @Mock
    MultiDomainCryptoService multiDomainCertificateProvider;

    @Mock
    protected DomainContextProvider domainProvider;

    @Mock
    CertificateService certificateService;

    @Mock
    PartyCoreMapper partyCoreConverter;

    @Mock
    CsvServiceImpl csvServiceImpl;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    MultiPartFileUtil multiPartFileUtil;

    @Mock
    private AuditService auditService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    KeystorePersistenceService keystorePersistenceService;

    @Mock
    CertificateHelper certificateHelper;

    @Mock
    SecurityProfileService securityProfileService;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void replaceTruststore(@Mock Domain domain, @Mock KeyStoreContentInfo storeInfo) {

        when(domainProvider.getCurrentDomain()).thenReturn(domain);

        // When
        truststoreResource.doUploadStore(storeInfo);
        verify(multiDomainCertificateProvider).replaceTrustStore(domainProvider.getCurrentDomain(), storeInfo);
    }

    @Test
    public void getTrustStoreEntries() {
        List<TrustStoreEntry> trustStoreEntries = new ArrayList<>();
        when(multiDomainCertificateProvider.getTrustStoreEntries(domainProvider.getCurrentDomain())).thenReturn(trustStoreEntries);

        List<TrustStoreEntry> res = truststoreResource.doGetStoreEntries();

        Assertions.assertEquals(trustStoreEntries, res);
    }

}
