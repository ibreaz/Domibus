package eu.domibus.core.crypto;

import com.google.common.collect.Lists;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomainSpi;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.security.cert.X509Certificate;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomainCryptoServiceImplTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private eu.domibus.api.multitenancy.Domain domain;

    @Mock
    private CertificateService certificateService;

    @Mock
    private KeystorePersistenceService keystorePersistenceService;

    @InjectMocks
    private DomainCryptoServiceImpl domainCryptoService;

    @BeforeEach
    public void setup() {
        
    }

    @Test
    public void init() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }


    @Test
    void initTooManyProviderForGivenIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn(dss);
        when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    void initNoProviderCorrespondToIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        lenient().when(defaultSpi.getIdentifier()).thenReturn(dss);
        lenient().when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList());
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    public void initTrustStore() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }

    @Test
    void addCertificateToKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.addCertificateToKeyStore(certificate, "red_gw_cert", true));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).addCertificateToKeyStore(any(), any(), anyBoolean());
    }

    @Test
    void removeCertificateFromKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.removeCertificateFromKeyStore("red_gw_cert"));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).removeCertificateFromKeyStore(any());
    }

    @Test
    void replaceKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        KeyStoreContentInfo storeInfo = Mockito.mock(KeyStoreContentInfo.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.replaceKeyStore(storeInfo));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).replaceKeyStoreAndGetIssues(any());
    }

    @Test
    void addAndRemoveCertificate_writableKeyStore_delegatedToTheIamProvider() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        when(iamProvider.addCertificateToKeyStore(certificate, "green_gw", true)).thenReturn(true);
        when(iamProvider.removeCertificateFromKeyStore("green_gw")).thenReturn(true);

        Assertions.assertTrue(domainCryptoService.addCertificateToKeyStore(certificate, "green_gw", true));
        Assertions.assertTrue(domainCryptoService.removeCertificateFromKeyStore("green_gw"));
    }

    private DomainCryptoServiceSpi initWithKeyStoreReadOnly(boolean readOnly) {
        final DomainCryptoServiceSpi iamProvider = Mockito.mock(DomainCryptoServiceSpi.class);
        when(iamProvider.getIdentifier()).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        when(domibusPropertyProvider.getProperty(domain, DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER)).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(iamProvider));
        domainCryptoService.init();

        KeystorePersistenceInfo keyStorePersistenceInfo = Mockito.mock(KeystorePersistenceInfo.class);
        lenient().when(keyStorePersistenceInfo.isReadOnly()).thenReturn(readOnly);
        lenient().when(keyStorePersistenceInfo.getName()).thenReturn("domibus.keystore");
        lenient().when(keystorePersistenceService.getKeyStorePersistenceInfo()).thenReturn(keyStorePersistenceInfo);
        return iamProvider;
    }
}

