package eu.domibus.web.rest;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.crypto.MultiDomainCryptoServiceImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.BrokenMockMultipartFile;
import eu.domibus.web.rest.ro.StoreEntryRO;
import eu.domibus.web.rest.ro.ValidationResponseRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.KeyStore;
import java.security.UnrecoverableKeyException;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_FILE_UPLOAD_MAX_SIZE;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_KEYSTORE_NAME;

public class KeyStoreResourceIT extends BaseResourceIT {
    public static final String KEYSTORES = "keystores";

    private static final String CONFIGURED_STORE_NAME = "gateway_keystore.jks";

    private static final String KEYSTORE_WITH_DIFFERENT_KEY_PASSWORD = "gateway_keystore_diff_passwords.jks";

    private static final String DIFFERENT_STORE_PASSWORD = "storePass123";

    private static final String DIFFERENT_KEY_PASSWORD = "keyPass456";

    private static final String CONFIGURED_PASSWORD = "test123";

    private static final String BLUE_GW_ALIAS = "blue_gw";

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeyStoreResourceIT.class);

    @Autowired
    private KeystoreResource storeResource;

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    DomibusConfigurationService domibusConfigurationService;

    @Autowired
    private MultiDomainCryptoServiceImpl multiDomainCryptoService;

    @Autowired
    CertificateHelper certificateHelper;

    @BeforeEach
    public void before() {
        super.setUp();
        resetInitialStore();
    }

    @Test
    public void replaceKeyStore() throws IOException {
        List<StoreEntryRO> entries = storeResource.listEntries().getStoreEntries();

        String fileName = "gateway_keystore2.jks";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);

        List<StoreEntryRO> newEntries = storeResource.listEntries().getStoreEntries();

        Assertions.assertNotEquals(entries.size(), newEntries.size());

    }

    @Test
    public void isChangedOnDisk() throws IOException {
        List<StoreEntryRO> trustStore = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(2, trustStore.size());

        boolean isChangedOnDisk = storeResource.isChangedOnDisk();
        Assertions.assertFalse(isChangedOnDisk);

        Path path = getPath("gateway_keystore2.jks");
        byte[] content = Files.readAllBytes(path);
        Path currentPath = getPath("gateway_keystore.jks");
        Files.write(currentPath, content, StandardOpenOption.WRITE);

        isChangedOnDisk = storeResource.isChangedOnDisk();
        Assertions.assertTrue(isChangedOnDisk);

        trustStore = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(2, trustStore.size());

        storeResource.reset();
        trustStore = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(1, trustStore.size());
    }

    private Path getPath(String newStoreName) {
        return Paths.get(domibusConfigurationService.getConfigLocation(), "domains", domainContextProvider.getCurrentDomainSafely().getCode(), KEYSTORES, newStoreName);
    }

    @Test
    public void testEmptyUpload() {
        String fileName = "gateway_keystore2.jks";
        byte[] content = new byte[]{};
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        try {
            storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);
            Assertions.fail("Expected exception was not raised!");
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("it was empty"));
        }
    }

    @Test
    public void testUploadWithIOException() {
        byte[] content = new byte[]{1};
        MultipartFile multiPartFile = new BrokenMockMultipartFile("file.jks", content);
        try {
            storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);
            Assertions.fail("Expected exception was not raised!");
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("could not read the content"));
        }
    }

    @Test
    public void testUploadWithMaxSize() throws IOException {
        Domain defaultDomain = new Domain("default", "default");
        String previousFileUploadMaxSize = domibusPropertyProvider.getProperty(defaultDomain, DOMIBUS_FILE_UPLOAD_MAX_SIZE);

        try {
            domibusPropertyProvider.setProperty(defaultDomain, DOMIBUS_FILE_UPLOAD_MAX_SIZE, "100", false);
            String fileName = "gateway_keystore2.jks";
            Path path = Paths.get(domibusConfigurationService.getConfigLocation(), KEYSTORES, fileName);
            byte[] content = Files.readAllBytes(path);
            MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

            storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);
            Assertions.fail("Expected exception was not raised!");
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("exceeds the maximum size limit"));
        }
        finally {
            domibusPropertyProvider.setProperty(defaultDomain, DOMIBUS_FILE_UPLOAD_MAX_SIZE, previousFileUploadMaxSize, false);
        }
    }

    @Test
    public void replaceKeyStoreWithWarningsRelatedToSecurityProfiles() throws IOException {
        List<StoreEntryRO> entries = storeResource.listEntries().getStoreEntries();

        String fileName = "keystore_security_profiles.jks";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        ValidationResponseRO response = storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);
        Assertions.assertTrue(response.getMessage().contains("Some issues were detected"));
        Assertions.assertEquals(1, response.getIssues().size());
        Assertions.assertTrue(response.getIssues().getFirst().getMessage().contains("Alias [blue_gw] which is defined in the properties file does not exist in the [KEYSTORE]"));
    }

    @Test
    public void replaceKeyStoreWithWarningsRelatedToSecurityProfiles2() throws IOException {
        domibusPropertyProvider.setProperty("domibus.security.profiles.active", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.transportProfile", "bdxr-transport-ebms3-as4-v1p0");

        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.signature.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.alias", "blue_gw2_rsa_sign");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.password", "test123");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.type", "RSA");

        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.encryption.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.alias", "blue_gw3_rsa_decrypt");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.password", "123456");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.type", "ECD");

        String fileName = "keystore_security_profiles_3.jks";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        ValidationResponseRO response = storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false);
        Assertions.assertTrue(response.getMessage().contains("Some issues were detected"));
        Assertions.assertEquals(2, response.getIssues().size());
        Assertions.assertTrue(response.getIssues().get(0).getMessage().contains("Alias [blue_gw2_rsa_sign] which is defined in the properties file does not exist in the [KEYSTORE]"));
        Assertions.assertTrue(response.getIssues().get(1).getMessage().contains("Alias [blue_gw3_rsa_decrypt] which is defined in the properties file does not exist in the [KEYSTORE]"));

        resetSecurityProfiles();
    }

    @Test
    public void replaceKeyStoreWithErrorRelatedToSecurityProfiles() throws IOException {
        List<StoreEntryRO> initialEntries = storeResource.listEntries().getStoreEntries();

        domibusPropertyProvider.setProperty("domibus.security.profiles.active", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.transportProfile", "bdxr-transport-ebms3-as4-v1p0");

        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.signature.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.alias", "blue_gw_rsa_sign");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.password", "test123");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.type", "RSA2");

        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.encryption.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.alias", "blue_gw_rsa_decrypt");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.password", "123456");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.type", "RSA");

        String fileName = "keystore_security_profiles_3.jks";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        CryptoException ex = Assertions.assertThrows(CryptoException.class,
                () -> storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false));
        Assertions.assertTrue(ex.getMessage().contains("Invalid [SIGN] certificate type in [KEYSTORE] with alias: [blue_gw_rsa_sign] used in security profile"));

        List<StoreEntryRO> finalEntries = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(initialEntries.size(), finalEntries.size());

        resetSecurityProfiles();
    }

    @Test
    public void replaceKeyStoreRejectsAliasWithoutSecurityProfileNamingConvention() throws IOException {
        List<StoreEntryRO> initialEntries = storeResource.listEntries().getStoreEntries();

        domibusPropertyProvider.setProperty("domibus.security.profiles.active", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.enabled", "true");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.transportProfile", "bdxr-transport-ebms3-as4-v1p0");

        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.signature.enabled", "true");
//        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.out.signature.keyIdentifier", "IssuerSerial");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.alias", "blue_gw");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.password", "test123");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.sign.type", "RSA");

        String fileName = "keystore_security_profiles_3.jks";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        CryptoException ex = Assertions.assertThrows(CryptoException.class,
                () -> storeResource.uploadKeystoreFile(multiPartFile, "test123", null, false));
        Assertions.assertTrue(ex.getMessage().contains("Invalid certificate alias [blue_gw] when security profiles are enabled. The alias must use the format <name>_<profile>_<purpose>, where <purpose> is sign, encrypt, or decrypt."));

        List<StoreEntryRO> finalEntries = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(initialEntries.size(), finalEntries.size());

        resetSecurityProfiles();
    }

    /**
     * Uploads a keystore whose store password differs from the password protecting its private keys.
     * The store properties on disk are kept, so the private keys are re-protected with the configured key password.
     */
    @Test
    public void replaceKeyStoreWithKeyPasswordDifferentFromStorePassword() throws Exception {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        KeystorePersistenceInfo persistenceInfo = multiDomainCryptoService.getKeyStorePersistenceInfo(domain);
        //the store password is read raw, so it is still encrypted when the password encryption is active
        String configuredStorePassword = persistenceInfo.getPassword();

        MultipartFile multiPartFile = getMultiPartFile(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORD);

        ValidationResponseRO response = storeResource.uploadKeystoreFile(multiPartFile, DIFFERENT_STORE_PASSWORD, DIFFERENT_KEY_PASSWORD, false);

        Assertions.assertTrue(response.getMessage().contains("successfully replaced"));
        Assertions.assertTrue(response.getIssues().isEmpty());

        List<StoreEntryRO> newEntries = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(1, newEntries.size());
        Assertions.assertEquals(BLUE_GW_ALIAS, newEntries.getFirst().getName());

        //the properties on disk were not changed
        Assertions.assertEquals(configuredStorePassword, persistenceInfo.getPassword());
        Assertions.assertEquals(CONFIGURED_PASSWORD, persistenceInfo.getKeyEntryPassword());

        //the private key of the uploaded store was read with its own password and re-protected with the configured one
        KeyStore keyStore = multiDomainCryptoService.getKeyStore(domain);
        Assertions.assertNotNull(keyStore.getKey(BLUE_GW_ALIAS, CONFIGURED_PASSWORD.toCharArray()));
    }

    /**
     * Uploads a keystore whose store password differs from the password protecting its private keys, allowing the
     * store properties on disk to be changed: both passwords of the uploaded store are then persisted.
     */
    @Test
    public void replaceKeyStoreWithDifferentKeyPasswordAndChangedDiskStoreProps() throws Exception {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        KeystorePersistenceInfo persistenceInfo = multiDomainCryptoService.getKeyStorePersistenceInfo(domain);

        try {
            //the uploaded store keeps the name and the type of the one on disk, so only its passwords are changed
            byte[] content = Files.readAllBytes(getPath(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORD));
            MultipartFile multiPartFile = new MockMultipartFile(CONFIGURED_STORE_NAME, CONFIGURED_STORE_NAME, "octetstream", content);

            storeResource.uploadKeystoreFile(multiPartFile, DIFFERENT_STORE_PASSWORD, DIFFERENT_KEY_PASSWORD, true);

            List<StoreEntryRO> newEntries = storeResource.listEntries().getStoreEntries();
            Assertions.assertEquals(1, newEntries.size());
            Assertions.assertEquals(BLUE_GW_ALIAS, newEntries.getFirst().getName());

            //both the store password and the private key password of the uploaded store were persisted
            Assertions.assertEquals(DIFFERENT_STORE_PASSWORD, persistenceInfo.getPassword());
            Assertions.assertEquals(DIFFERENT_KEY_PASSWORD, persistenceInfo.getKeyEntryPassword());

            KeyStore keyStore = multiDomainCryptoService.getKeyStore(domain);
            Assertions.assertNotNull(keyStore.getKey(BLUE_GW_ALIAS, DIFFERENT_KEY_PASSWORD.toCharArray()));
        } finally {
            persistenceInfo.updateKeyEntryPassword(CONFIGURED_PASSWORD);
            persistenceInfo.updatePassword(CONFIGURED_PASSWORD);
            //the store on disk is protected with the uploaded passwords, so it is restored to match the configured ones
            resetInitialStore();
        }
    }

    /**
     * The private keys of the uploaded store cannot be read with the store password when they are protected by their own one.
     */
    @Test
    public void replaceKeyStoreWithWrongKeyPassword() throws Exception {
        List<StoreEntryRO> initialEntries = storeResource.listEntries().getStoreEntries();

        MultipartFile multiPartFile = getMultiPartFile(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORD);

        CryptoException ex = Assertions.assertThrows(CryptoException.class,
                () -> storeResource.uploadKeystoreFile(multiPartFile, DIFFERENT_STORE_PASSWORD, DIFFERENT_STORE_PASSWORD, false));
        //the exception is unwrapped down to its root cause, which is the failure to read the private key
        Assertions.assertTrue(ex.getMessage().contains(UnrecoverableKeyException.class.getSimpleName()), ex.getMessage());

        List<StoreEntryRO> finalEntries = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(initialEntries.size(), finalEntries.size());
    }

    private MultipartFile getMultiPartFile(String fileName) throws IOException {
        byte[] content = Files.readAllBytes(getPath(fileName));
        return new MockMultipartFile(fileName, fileName, "octetstream", content);
    }

    private void resetInitialStore() {
        try {
            String storePassword = "test123";
            Domain domain = DomainService.DEFAULT_DOMAIN;
            Path path = getPath("gateway_keystore_original.jks");
            byte[] content = Files.readAllBytes(path);
            KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_KEYSTORE_NAME, "gateway_keystore.jks", content, storePassword);
            multiDomainCryptoService.replaceKeyStore(domain, storeInfo);
        } catch (Exception e) {
            LOG.info("Error restoring initial keystore", e);
        }
    }

    private void resetSecurityProfiles() {
        domibusPropertyProvider.setProperty("domibus.security.profiles.active", "false");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.enabled", "false");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.signature.enabled", "false");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.encryption.enabled", "false");
    }
}
