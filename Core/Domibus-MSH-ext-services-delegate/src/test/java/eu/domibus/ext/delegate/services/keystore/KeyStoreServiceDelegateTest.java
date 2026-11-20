package eu.domibus.ext.delegate.services.keystore;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.PrivateKeyPasswordProvider;
import eu.domibus.core.certificate.CertificateHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.security.KeyStore;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author maierga
 * @since 6.0.0
 */
class KeyStoreServiceDelegateTest {

    private static final String ALIAS = "blue_gw_rsa_decrypt";

    private static final String STORE_PASSWORD = "test123";

    @InjectMocks
    private KeyStoreServiceDelegate keyStoreServiceDelegate;

    @Mock
    private MultiDomainCryptoService multiDomainCryptoService;

    @Mock
    private DomainContextProvider domainProvider;

    @Mock
    private CertificateService certificateService;

    @Mock
    private CertificateHelper certificateHelper;

    @Mock
    private KeystorePersistenceService keystorePersistenceService;

    @Mock
    private KeystorePersistenceInfo keystorePersistenceInfo;

    @Mock
    private SecurityProviderService securityProviderService;

    @Captor
    private ArgumentCaptor<PrivateKeyPasswordProvider> privateKeyPasswordProviderCaptor;

    @BeforeEach
    void setupMocks() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void addEntry_loadsTheSourceStoreTryingThePrivateKeyPasswordsOfTheDomibusKeyStore() throws Exception {
        // given
        byte[] content = {1, 2, 3};
        KeyStore source = KeyStore.getInstance("PKCS12");
        when(domainProvider.getCurrentDomain()).thenReturn(DomainService.DEFAULT_DOMAIN);
        when(certificateHelper.getNewKeystore(eq("PKCS12"), eq(content), eq(STORE_PASSWORD), any(PrivateKeyPasswordProvider.class))).thenReturn(source);
        when(certificateService.isKeyEntry(source, ALIAS)).thenReturn(true);
        when(keystorePersistenceService.getKeyStorePersistenceInfo()).thenReturn(keystorePersistenceInfo);
        when(keystorePersistenceInfo.getPrivateKeyPasswords()).thenReturn(List.of("123456"));

        // when
        keyStoreServiceDelegate.addEntry(content, "PKCS12", STORE_PASSWORD, ALIAS);

        // then
        verify(certificateHelper).getNewKeystore(eq("PKCS12"), eq(content), eq(STORE_PASSWORD), privateKeyPasswordProviderCaptor.capture());
        assertEquals(List.of("123456"), privateKeyPasswordProviderCaptor.getValue().getPrivateKeyPasswords());
        verify(multiDomainCryptoService).addEntriesToKeyStore(DomainService.DEFAULT_DOMAIN, source, STORE_PASSWORD, ALIAS);
    }
}
