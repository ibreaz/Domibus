package eu.domibus.core.crypto;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.crypto.DomibusCryptoType;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.CertificateEntry;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.cache.DomibusCacheKey;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.core.crypto.api.DomainCryptoService;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)

public class MultiDomainCryptoServiceImplTest {

    @InjectMocks
    private MultiDomainCryptoServiceImpl mdCryptoService;

    @Mock
    private DomainCryptoServiceFactory domainCryptoServiceFactory;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    private CertificateService certificateService;

    @Mock
    private CertificateHelper certificateHelper;

    @Mock
    private DomainService domainService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private ObjectProvider<DomibusCryptoType> domibusCryptoTypes;

    @Spy
    private DomibusCacheService domibusCacheService = new DomibusCacheService();

    @Test
    public void getX509Certificates() throws WSSecurityException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        DomainCryptoService res = mdCryptoService.getDomainCertificateProvider(domain);
        assertEquals(cryptoService, res);

        DomainCryptoService res2 = mdCryptoService.getDomainCertificateProvider(domain);
        assertEquals(cryptoService, res2);

        verify(domainCryptoServiceFactory, times(1)).domainCryptoService(domain);
    }

    @Test
    public void getPrivateKeyPassword() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String privateKeyAlias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.getPrivateKeyPassword(domain, privateKeyAlias);
        verify(cryptoService).getPrivateKeyPassword(privateKeyAlias);
    }

    @Test
    public void refreshTrustStore() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.resetTrustStore(domain);
        verify(cryptoService).resetTrustStore();
    }

    @Test
    public void replaceTrustStore() {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        KeyStoreContentInfo storeInfo = mock(KeyStoreContentInfo.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.replaceTrustStore(domain, storeInfo);
        verify(cryptoService).replaceTrustStore(storeInfo);
    }

    @Test
    public void getKeyStore() {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.getKeyStore(domain);
        verify(cryptoService).getKeyStore();
    }

    @Test
    public void getTrustStore() {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.getTrustStore(domain);
        verify(cryptoService).getTrustStore();
    }

    @Test
    public void isCertificateChainValid() {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.isCertificateChainValid(domain, alias);
        verify(cryptoService).isCertificateChainValid(alias);
    }

    /**
     * The result is cached for the certificate held under the alias, identified by its fingerprint, so that a
     * certificate replaced under the same alias is validated itself.
     */
    @Test
    public void isCertificateChainValidCachesTheResultForTheCertificateOfTheAlias() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        X509Certificate certificate = mock(X509Certificate.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);
        when(cryptoService.getCertificateFromTrustStore(alias)).thenReturn(certificate);
        when(certificateService.extractFingerprints(certificate)).thenReturn("fingerprint");
        when(cryptoService.isCertificateChainValid(alias)).thenReturn(true);

        boolean certificateChainValid = mdCryptoService.isCertificateChainValid(domain, alias);

        assertTrue(certificateChainValid);
        verify(domibusCacheService).getCertificateValidationResult(
                eq(new DomibusCacheKey.CertificateValidation(domain.getCode(), alias, "fingerprint")), any());
    }

    /** A truststore that cannot be read is reported as a certificate error and the chain is not validated. */
    @Test
    public void isCertificateChainValidReportsAnUnreadableTruststore() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);
        when(cryptoService.getCertificateFromTrustStore(alias)).thenThrow(new KeyStoreException("The truststore is not initialized"));

        assertThrows(DomibusCertificateException.class, () -> mdCryptoService.isCertificateChainValid(domain, alias));

        verify(cryptoService, never()).isCertificateChainValid(alias);
    }

    @Test
    public void getCertificateFromKeystore() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.getCertificateFromKeystore(domain, alias);
        verify(cryptoService).getCertificateFromKeyStore(alias);
    }

    @Test
    public void addCertificate() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        boolean overwrite = true;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        X509Certificate certificate = mock(X509Certificate.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.addCertificateToTrustStore(domain, certificate, alias, overwrite);
        verify(cryptoService).addCertificateToTrustStore(certificate, alias, overwrite);
    }

    @Test
    public void addCertificates() {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        boolean overwrite = true;
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);
        List<CertificateEntry> certificates = new ArrayList<>();
        mdCryptoService.addCertificatesToTrustStore(domain, certificates, overwrite);
        verify(cryptoService).addCertificatesToTrustStore(certificates, overwrite);
    }

    @Test
    public void getCertificateFromTruststore() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.getCertificateFromTruststore(domain, alias);
        verify(cryptoService).getCertificateFromTrustStore(alias);
    }

    @Test
    public void removeCertificate() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String alias = "blue_gw";
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.removeCertificateFromTrustStore(domain, alias);
        verify(cryptoService).removeCertificateFromTrustStore(alias);
    }

    @Test
    public void removeCertificates() throws KeyStoreException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        List<String> aliases = Arrays.asList("blue_gw", "red_gw");
        DomainCryptoServiceImpl cryptoService = mock(DomainCryptoServiceImpl.class);
        when(domainCryptoServiceFactory.domainCryptoService(domain)).thenReturn(cryptoService);

        mdCryptoService.removeCertificatesFromTrustStore(domain, aliases);
        verify(cryptoService).removeCertificatesFromTrustStore(aliases);
    }
}
