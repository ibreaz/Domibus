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
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.Provider;
import java.security.Security;
import java.security.UnrecoverableKeyException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The keystore tries the configured private key passwords for the keys that cannot be decrypted with the store password.
 * When the keystore is changed and saved, these keys keep their own password in the saved file.
 *
 * @author maierga
 * @since 6.0.0
 */
@ExtendWith(MockitoExtension.class)
class KeyStorePersistenceServiceImplPrivateKeyPasswordsTest {

    private static final Domain DOMAIN = DomainService.DEFAULT_DOMAIN;

    private static final String STORE_RESOURCE = "/keystores/gateway_keystore_secProf_difPass.p12";

    private static final String STORE_LOCATION = "/data/domibus/keystores/gateway_keystore.p12";

    private static final String STORE_NAME = "keystore";

    private static final String STORE_PASSWORD = "test123";

    private static final String REMOVED_ALIAS = "blue_gw";

    private static final String SIGN_KEY_ALIAS = "blue_gw_rsa_sign";

    private static final String DECRYPT_KEY_ALIAS = "blue_gw_rsa_decrypt";

    private static final String DECRYPT_KEY_PASSWORD = "123456";

    private static final List<String> PRIVATE_KEY_PASSWORDS = List.of(STORE_PASSWORD, DECRYPT_KEY_PASSWORD);

    @Mock
    private PasswordDecryptionService passwordDecryptionService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private KeystorePersistenceInfo persistenceInfo;

    private InMemoryKeyStorePersistenceService keyStorePersistenceService;

    private Provider initialBouncyCastle;

    private int initialBouncyCastlePosition;

    @BeforeEach
    void setUp() throws IOException {
        rememberInitialBouncyCastle();
        byte[] storeFileContent = readStoreResource();
        keyStorePersistenceService = new InMemoryKeyStorePersistenceService(passwordDecryptionService, domainContextProvider, domibusPropertyProvider,
                storeFileContent);
    }

    @AfterEach
    void restoreInitialBouncyCastle() {
        removeBouncyCastle();
        if (initialBouncyCastle != null) {
            Security.insertProviderAt(initialBouncyCastle, initialBouncyCastlePosition);
        }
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
        stubPersistedKeyStore();

        // when
        KeyStoreContentInfo storeInfo = keyStorePersistenceService.loadStore(persistenceInfo);

        // then
        assertEquals(PRIVATE_KEY_PASSWORDS, storeInfo.getPrivateKeyPasswordProvider().getPrivateKeyPasswords());
    }

    /**
     * Checked with BouncyCastle as the first provider, like on Tomcat, and at position 3, like on Weblogic.
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void saveStore_entryRemovedFromStoreHavingAKeyWithItsOwnPassword_theKeyKeepsItsPasswordInTheSavedFile(int bouncyCastlePosition) throws Exception {
        // given
        stubPersistedKeyStore();
        registerBouncyCastleAt(bouncyCastlePosition);
        KeyStore store = loadStoreFile();
        store.deleteEntry(REMOVED_ALIAS);

        // when
        keyStorePersistenceService.saveStore(store, persistenceInfo);
        KeyStore reloadedStore = loadStoreFile();

        // then
        assertEquals(BouncyCastleProvider.PROVIDER_NAME, store.getProvider().getName());
        assertEquals(Set.of(SIGN_KEY_ALIAS, DECRYPT_KEY_ALIAS), aliases(reloadedStore));
        assertNotNull(reloadedStore.getKey(DECRYPT_KEY_ALIAS, DECRYPT_KEY_PASSWORD.toCharArray()));
        KeyStore savedFile = loadSavedFileWithSun();
        assertEquals(Set.of(SIGN_KEY_ALIAS, DECRYPT_KEY_ALIAS), aliases(savedFile));
        assertNotNull(savedFile.getKey(SIGN_KEY_ALIAS, STORE_PASSWORD.toCharArray()));
        assertNotNull(savedFile.getKey(DECRYPT_KEY_ALIAS, DECRYPT_KEY_PASSWORD.toCharArray()));
        assertThrows(UnrecoverableKeyException.class, () -> savedFile.getKey(DECRYPT_KEY_ALIAS, STORE_PASSWORD.toCharArray()));
    }

    /**
     * Keeps the store file in memory instead of reading and writing it with the configuration manager.
     */
    private static class InMemoryKeyStorePersistenceService extends KeyStorePersistenceServiceImpl {

        private byte[] storeFileContent;

        InMemoryKeyStorePersistenceService(PasswordDecryptionService passwordDecryptionService, DomainContextProvider domainContextProvider,
                                           DomibusPropertyProvider domibusPropertyProvider, byte[] storeFileContent) {
            super(new CertificateHelper(), passwordDecryptionService, domainContextProvider, domibusPropertyProvider,
                    mock(DomibusRawPropertyProvider.class), mock(BackupService.class));
            this.storeFileContent = storeFileContent;
        }

        @Override
        protected boolean storeFileExists(String storeFileLocation) {
            return true;
        }

        @Override
        protected byte[] getStoreContentFromFile(String location, String name) {
            return storeFileContent;
        }

        @Override
        protected void doSaveStore(byte[] storeContent, String storeFileLocation, KeystorePersistenceInfo persistenceInfo) {
            storeFileContent = storeContent;
        }
    }

    /**
     * The persisted keystore is a PKCS12 file having a private key with its own password, which is among the configured ones.
     */
    private void stubPersistedKeyStore() {
        when(persistenceInfo.getName()).thenReturn(STORE_NAME);
        when(persistenceInfo.getFileLocation()).thenReturn(STORE_LOCATION);
        when(persistenceInfo.getType()).thenReturn("pkcs12");
        when(persistenceInfo.getPassword()).thenReturn(STORE_PASSWORD);
        when(persistenceInfo.getPrivateKeyPasswords()).thenReturn(PRIVATE_KEY_PASSWORDS);
        when(passwordDecryptionService.decryptPropertyIfEncrypted(any(), eq(STORE_NAME + ".password"), eq(STORE_PASSWORD))).thenReturn(STORE_PASSWORD);
    }

    /**
     * Same as CertificateService.getStore, used when an entry is added to or removed from the keystore.
     */
    private KeyStore loadStoreFile() {
        return keyStorePersistenceService.loadStore(persistenceInfo).loadKeyStore();
    }

    /**
     * SUN checks the password of each private key, like keytool does, while BouncyCastle ignores it.
     * BouncyCastle is removed, otherwise SUN uses its algorithms and fails to load the file.
     */
    private KeyStore loadSavedFileWithSun() throws Exception {
        removeBouncyCastle();
        KeyStore keyStore = KeyStore.getInstance("PKCS12", "SUN");
        try (InputStream stream = new ByteArrayInputStream(keyStorePersistenceService.getStoreContentFromFile(STORE_LOCATION, STORE_NAME))) {
            keyStore.load(stream, STORE_PASSWORD.toCharArray());
        }
        return keyStore;
    }

    private static Set<String> aliases(KeyStore keyStore) throws KeyStoreException {
        return new TreeSet<>(Collections.list(keyStore.aliases()));
    }

    private static byte[] readStoreResource() throws IOException {
        try (InputStream stream = KeyStorePersistenceServiceImplPrivateKeyPasswordsTest.class.getResourceAsStream(STORE_RESOURCE)) {
            return stream.readAllBytes();
        }
    }

    /**
     * Same as BouncyCastleInitializer.registerBouncyCastle in Domibus.
     */
    private static void registerBouncyCastleAt(int position) {
        removeBouncyCastle();
        Security.insertProviderAt(new BouncyCastleProvider(), position);
    }

    /**
     * Keeps the BouncyCastle provider registered before this test, if any, so it can be put back at the same position.
     */
    private void rememberInitialBouncyCastle() {
        initialBouncyCastle = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME);
        if (initialBouncyCastle != null) {
            initialBouncyCastlePosition = List.of(Security.getProviders()).indexOf(initialBouncyCastle) + 1;
        }
    }

    private static void removeBouncyCastle() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
    }
}
