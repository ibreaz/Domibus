package eu.domibus.web.rest;

import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.converter.PartyCoreMapper;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TLSMshTruststoreResourceTest {

    @InjectMocks
    TLSMshTruststoreResource tlsMshTruststoreResource;

    @Mock
    TLSMshCertificateManager tlsMshCertificateManager;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    SecurityProfileProvider securityProfileProvider;

    @Mock
    PartyCoreMapper coreMapper;

    @Mock
    CsvServiceImpl csvServiceImpl;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    MultiPartFileUtil multiPartFileUtil;

    @Mock
    private AuditService auditService;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    CertificateHelper certificateHelper;

    @Mock
    KeystorePersistenceService keystorePersistenceService;

    @Mock
    SecurityProfileService securityProfileService;

    @Test
    public void replaceTruststore(@Mock KeyStoreContentInfo storeInfo) {

        // When
        tlsMshTruststoreResource.doUploadStore(storeInfo);
        verify(tlsMshCertificateManager).replaceTrustStore(storeInfo);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void addTLSCertificateOK() {
        byte[] content = {1, 0, 1};
        String filename = "filename", alias = "blue_gw";
        MultipartFile multiPartFile = new MockMultipartFile("name", filename, "octetstream", content);
        when(tlsMshCertificateManager.addCertificate(content, alias)).thenReturn(true);

        String outcome = tlsMshTruststoreResource.addTLSCertificate(multiPartFile, alias);

        Assertions.assertTrue(outcome.contains("Certificate [" + alias + "] has been successfully added to the [" + tlsMshTruststoreResource.getStoreName() + "]."));
        verify(tlsMshCertificateManager).addCertificate(content, alias);
    }

    @Test
    public void addTLSCertificaEmpty() {
        MultipartFile multiPartFile = new MockMultipartFile("cert", new byte[]{});

        try {
            tlsMshTruststoreResource.addTLSCertificate(multiPartFile, "");
            Assertions.fail();
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("Please provide an alias for the certificate."));
        }
    }
}
