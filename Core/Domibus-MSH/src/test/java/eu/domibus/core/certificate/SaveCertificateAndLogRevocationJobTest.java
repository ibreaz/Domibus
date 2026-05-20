package eu.domibus.core.certificate;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.crypto.MultiDomainCryptoServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import java.security.KeyStore;
import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.*;

/**
 * @author Soumya Chandran
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SaveCertificateAndLogRevocationJobTest {
    @InjectMocks
    SaveCertificateAndLogRevocationJob saveCertificateAndLogRevocationJob;

    @Mock
    private CertificateService certificateService;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomainService domainService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private MultiDomainCryptoServiceImpl multiDomainCertificateProvider;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain, @Mock KeyStore trustStore, @Mock KeyStore keyStore) {
        when(multiDomainCertificateProvider.getTrustStore(domain)).thenReturn(trustStore);
        when(multiDomainCertificateProvider.getKeyStore(domain)).thenReturn(keyStore);
        saveCertificateAndLogRevocationJob.executeJob(context, domain);
        verify(certificateService).saveCertificateAndLogRevocation(eq(trustStore), eq(keyStore), any(BooleanSupplier.class));
        verify(certificateService).sendCertificateAlerts(any(BooleanSupplier.class));
    }

    @Test
    public void setQuartzJobSecurityContext() {

        saveCertificateAndLogRevocationJob.setQuartzJobSecurityContext();
        verify(authUtils).setAuthenticationToSecurityContext("domibus-quartz", "domibus-quartz", AuthRole.ROLE_AP_ADMIN);
    }
}
