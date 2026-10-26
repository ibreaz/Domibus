package eu.domibus.core.certificate;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.util.backup.BackupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The keystore tries the configured private key passwords for the keys that cannot be decrypted with the store password.
 *
 * @author maierga
 * @since 6.0.0
 */
@ExtendWith(MockitoExtension.class)
class KeyStorePersistenceServiceImplPrivateKeyPasswordsTest {

    private static final Domain DOMAIN = DomainService.DEFAULT_DOMAIN;

    @Mock
    private CertificateHelper certificateHelper;

    @Mock
    private PasswordDecryptionService passwordDecryptionService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private KeyStorePersistenceServiceImpl keyStorePersistenceService;

    @BeforeEach
    void setUp() {
        keyStorePersistenceService = spy(new KeyStorePersistenceServiceImpl(certificateHelper, passwordDecryptionService, domainContextProvider,
                domibusPropertyProvider, mock(DomibusRawPropertyProvider.class), mock(BackupService.class)));
    }

    @Test
    void keyStorePrivateKeyPasswords_returnsTheLegacyAndTheSecurityProfilePasswordsOnce() {
        // given
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(DOMAIN);
        when(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD)).thenReturn("test123");
        when(domibusPropertyProvider.getNestedProperties(DOMAIN, DOMIBUS_SECURITY_PROFILE)).thenReturn(List.of(
                "rsa", "rsa.key.private.sign.alias", "rsa.key.private.sign.password", "rsa.key.private.decrypt.password",
                "ecc.key.private.decrypt.password"));
        when(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_SECURITY_PROFILE + ".rsa.key.private.sign.password")).thenReturn("test123");
        when(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_SECURITY_PROFILE + ".rsa.key.private.decrypt.password")).thenReturn("123456");
        when(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_SECURITY_PROFILE + ".ecc.key.private.decrypt.password")).thenReturn("");

        // when
        List<String> passwords = keyStorePersistenceService.getKeyStorePersistenceInfo().getPrivateKeyPasswords();

        // then
        assertEquals(List.of("test123", "123456"), passwords);
    }

    @Test
    void keyStorePrivateKeyPasswords_noCurrentDomain_returnsNoPassword() {
        // given
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(null);

        // when
        List<String> passwords = keyStorePersistenceService.getKeyStorePersistenceInfo().getPrivateKeyPasswords();

        // then
        assertTrue(passwords.isEmpty());
        verifyNoInteractions(domibusPropertyProvider);
    }

    @Test
    void trustStorePrivateKeyPasswords_returnsNoPassword() {
        // when
        List<String> passwords = keyStorePersistenceService.getTrustStorePersistenceInfo().getPrivateKeyPasswords();

        // then
        assertTrue(passwords.isEmpty());
        verifyNoInteractions(domibusPropertyProvider);
    }

    @Test
    void loadStore_theLoadedStoreTriesThePrivateKeyPasswordsOfThePersistedStore() {
        // given
        KeystorePersistenceInfo persistenceInfo = mock(KeystorePersistenceInfo.class);
        when(persistenceInfo.getName()).thenReturn("keystore");
        when(persistenceInfo.getFileLocation()).thenReturn("/data/domibus/keystores/gateway_keystore.p12");
        when(persistenceInfo.getType()).thenReturn("pkcs12");
        when(persistenceInfo.getPassword()).thenReturn("test123");
        when(persistenceInfo.getPrivateKeyPasswords()).thenReturn(List.of("123456"));
        byte[] content = {1, 2, 3};
        doReturn(content).when(keyStorePersistenceService).getStoreContentFromFile("/data/domibus/keystores/gateway_keystore.p12", "keystore");
        when(passwordDecryptionService.decryptPropertyIfEncrypted(any(), eq("keystore.password"), eq("test123"))).thenReturn("test123");
        when(certificateHelper.createStoreContentInfo("keystore", "gateway_keystore.p12", content, "test123", "pkcs12", false))
                .thenReturn(new KeyStoreContentInfo());

        // when
        KeyStoreContentInfo storeInfo = keyStorePersistenceService.loadStore(persistenceInfo);

        // then
        assertEquals(List.of("123456"), storeInfo.getPrivateKeyPasswordProvider().getPrivateKeyPasswords());
    }
}
