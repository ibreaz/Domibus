package eu.domibus.web.rest;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.KeyStoreContentInfo;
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
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_FILE_UPLOAD_MAX_SIZE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEYSTORE_LOCATION;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_KEYSTORE_NAME;

public class KeyStoreResourceIT extends BaseResourceIT {
    public static final String KEYSTORES = "keystores";

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeyStoreResourceIT.class);

    private static final String KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS = "gateway_keystore_secProf_difPass.p12";

    private static final Set<String> KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS_ALIASES = Set.of("blue_gw", "blue_gw_rsa_sign", "blue_gw_rsa_decrypt");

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

        String fileName = "gateway_keystore2.p12";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        storeResource.uploadKeystoreFile(multiPartFile, "test123", false);

        List<StoreEntryRO> newEntries = storeResource.listEntries().getStoreEntries();

        Assertions.assertNotEquals(entries.size(), newEntries.size());

    }

    @Test
    public void isChangedOnDisk() throws IOException {
        List<StoreEntryRO> trustStore = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(2, trustStore.size());

        boolean isChangedOnDisk = storeResource.isChangedOnDisk();
        Assertions.assertFalse(isChangedOnDisk);

        Path path = getPath("gateway_keystore2.p12");
        byte[] content = Files.readAllBytes(path);
        Path currentPath = getPath("gateway_keystore.p12");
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
        String fileName = "gateway_keystore2.p12";
        byte[] content = new byte[]{};
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        try {
            storeResource.uploadKeystoreFile(multiPartFile, "test123", false);
            Assertions.fail("Expected exception was not raised!");
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("it was empty"));
        }
    }

    @Test
    public void testUploadWithIOException() {
        byte[] content = new byte[]{1};
        MultipartFile multiPartFile = new BrokenMockMultipartFile("file.p12", content);
        try {
            storeResource.uploadKeystoreFile(multiPartFile, "test123", false);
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
            String fileName = "gateway_keystore2.p12";
            Path path = Paths.get(domibusConfigurationService.getConfigLocation(), KEYSTORES, fileName);
            byte[] content = Files.readAllBytes(path);
            MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

            storeResource.uploadKeystoreFile(multiPartFile, "test123", false);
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

        String fileName = "keystore_security_profiles.p12";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        ValidationResponseRO response = storeResource.uploadKeystoreFile(multiPartFile, "test123", false);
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

        String fileName = "keystore_security_profiles_3.p12";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        ValidationResponseRO response = storeResource.uploadKeystoreFile(multiPartFile, "test123", false);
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

        String fileName = "keystore_security_profiles_3.p12";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        CryptoException ex = Assertions.assertThrows(CryptoException.class,
                () -> storeResource.uploadKeystoreFile(multiPartFile, "test123", false));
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

        String fileName = "keystore_security_profiles_3.p12";
        Path path = getPath(fileName);
        byte[] content = Files.readAllBytes(path);
        MultipartFile multiPartFile = new MockMultipartFile(fileName, fileName, "octetstream", content);

        CryptoException ex = Assertions.assertThrows(CryptoException.class,
                () -> storeResource.uploadKeystoreFile(multiPartFile, "test123", false));
        Assertions.assertTrue(ex.getMessage().contains("Invalid certificate alias [blue_gw] when security profiles are enabled. The alias must use the format <name>_<profile>_<purpose>, where <purpose> is sign, encrypt, or decrypt."));

        List<StoreEntryRO> finalEntries = storeResource.listEntries().getStoreEntries();
        Assertions.assertEquals(initialEntries.size(), finalEntries.size());

        resetSecurityProfiles();
    }

    @Test
    public void replaceKeyStoreHavingAPrivateKeyWithItsOwnPassword() throws IOException {
        // given
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.password", "123456");
        MultipartFile multiPartFile = readKeyStoreFile(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS);

        // when
        storeResource.uploadKeystoreFile(multiPartFile, "test123", false);

        // then
        Assertions.assertEquals(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS_ALIASES, getKeyStoreAliases());
    }

    @Test
    public void replaceKeyStoreFileHavingAPrivateKeyWithItsOwnPassword_isReloadedFromDisk() throws IOException {
        // given
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.password", "123456");
        String initialLocation = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEYSTORE_LOCATION);
        MultipartFile multiPartFile = readKeyStoreFile(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS);

        try {
            // when
            storeResource.uploadKeystoreFile(multiPartFile, "test123", true);

            // then
            Assertions.assertTrue(domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEYSTORE_LOCATION).endsWith(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS));
            Assertions.assertFalse(storeResource.isChangedOnDisk());
            Assertions.assertEquals(KEYSTORE_WITH_DIFFERENT_KEY_PASSWORDS_ALIASES, getKeyStoreAliases());
        } finally {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_KEYSTORE_LOCATION, initialLocation);
        }
    }

    private MultipartFile readKeyStoreFile(String fileName) throws IOException {
        byte[] content = Files.readAllBytes(getPath(fileName));
        return new MockMultipartFile(fileName, fileName, "octetstream", content);
    }

    private Set<String> getKeyStoreAliases() {
        return storeResource.listEntries().getStoreEntries().stream()
                .map(StoreEntryRO::getName)
                .collect(Collectors.toSet());
    }

    private void resetInitialStore() {
        try {
            String storePassword = "test123";
            Domain domain = DomainService.DEFAULT_DOMAIN;
            Path path = getPath("gateway_keystore_original.p12");
            byte[] content = Files.readAllBytes(path);
            KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_KEYSTORE_NAME, "gateway_keystore.p12", content, storePassword, false);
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
