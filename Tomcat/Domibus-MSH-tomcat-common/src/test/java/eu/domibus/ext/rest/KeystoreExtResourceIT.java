package eu.domibus.ext.rest;

import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.ext.rest.util.LegacyRestUtil;
import eu.domibus.ext.rest.util.RestUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.CertificateTestUtils;
import eu.domibus.web.rest.DomibusHttpSessionStrategy;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.hamcrest.MatcherAssert;
import org.hamcrest.core.StringContains;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;

import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_KEYSTORE_NAME;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IT for the keystore public REST API: download, list, upload, add and remove certificates, plus authorization.
 * The keystore (gateway_keystore.p12, aliases blue_gw + red_gw) is already loaded by the test setup.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class KeystoreExtResourceIT extends StoreExtResourceBaseIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeystoreExtResourceIT.class);

    public static final String TEST_ENDPOINT_RESOURCE = "/ext/keystore";
    public static final String TEST_ENDPOINT_DOWNLOAD = TEST_ENDPOINT_RESOURCE + "/download";
    public static final String TEST_ENDPOINT_ENTRIES = TEST_ENDPOINT_RESOURCE + "/entries";
    public static final String TEST_ENDPOINT_ADD = TEST_ENDPOINT_ENTRIES;
    public static final String TEST_ENDPOINT_DELETE = TEST_ENDPOINT_RESOURCE + "/entries/{alias}";

    private static final String KEYSTORES = "keystores";

    private static final String RSA_DECRYPT_PASSWORD = "domibus.security.profile.rsa.key.private.decrypt.password";

    @Autowired
    private MultiDomainCryptoService multiDomainCryptoService;

    @Autowired
    private CertificateHelper certificateHelper;

    @Autowired
    private DomibusConfigurationService domibusConfigurationService;

    @BeforeEach
    public void before() throws Exception {
        super.setUp(DomibusHttpSessionStrategy.SHARED_SESSION);
        restUtil = new RestUtil(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD, mockMvc);
        legacyRestUtil = new LegacyRestUtil(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD, mockMvc);
        resetInitialStore();
    }

    private void resetInitialStore() {
        try {
            Domain domain = DomainService.DEFAULT_DOMAIN;
            Path path = Paths.get(domibusConfigurationService.getConfigLocation(), "domains", domain.getCode(), KEYSTORES, "gateway_keystore_original.p12");
            byte[] content = Files.readAllBytes(path);
            KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_KEYSTORE_NAME, "gateway_keystore.p12", content, "test123", false);
            multiDomainCryptoService.replaceKeyStore(domain, storeInfo);
        } catch (SameResourceCryptoException e) {
            LOG.info("Keystore already reset");
        } catch (Exception e) {
            LOG.info("Error restoring initial keystore", e);
        }
    }

    @Test
    public void downloadKeyStore() throws Exception {
        //when
        MvcResult result = downloadStore(TEST_ENDPOINT_DOWNLOAD);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertNotNull(content);
        Assertions.assertFalse(content.isEmpty());
    }

    @Test
    public void downloadKeyStoreContainsExpectedFilename() throws Exception {
        //when
        MvcResult result = downloadStore(TEST_ENDPOINT_DOWNLOAD);

        //then
        String contentDisposition = result.getResponse().getHeader("Content-Disposition");
        Assertions.assertNotNull(contentDisposition);
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString("attachment; filename=" + KeystoreExtResource.DOMIBUS_KEYSTORE));
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString(".p12"));
    }

    @Test
    public void getEntries() throws Exception {
        //when
        MvcResult result = getStoreEntries(TEST_ENDPOINT_ENTRIES);

        //then
        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("blue_gw"));
    }

    @Test
    public void downloadKeyStore_noUser() throws Exception {
        mockMvc.perform(get(TEST_ENDPOINT_DOWNLOAD))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getEntries_noUser() throws Exception {
        mockMvc.perform(get(TEST_ENDPOINT_ENTRIES))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getEntries_notAdmin() throws Exception {
        createUser();

        mockMvc.perform(get(TEST_ENDPOINT_ENTRIES)
                        .with(httpBasic(TEST_ROLE_USER_USERNAME, TEST_ROLE_USER_PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void uploadKeyStore() throws Exception {
        //when
        MvcResult result = uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Keystore file has been successfully replaced.\"", content);
    }

    @Test
    public void delete() throws Exception {
        //given
        uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = legacyRestUtil.deleteEntryFromStore(TEST_ENDPOINT_DELETE, "blue_gw");

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Entry [blue_gw] has been successfully removed from the keystore.\"", content);
    }

    @Test
    public void addKeystoreEntry_noKeystorePassword() throws Exception {
        //given
        InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/jks_nopass.jks");

        //when
        MvcResult result = legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "jks_nopass.jks", "", "rsa_valid_nopass");

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Entry [rsa_valid_nopass] has been successfully added to the keystore.\"", content);
    }

    @Test
    public void addKeystoreEntry_keystorePassword() throws Exception {
        //given
        // Domibus cannot handle keystores without extension yet
        // InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123");

        // BC, once registered in the Security providers list, tries to unlock all key entries using the keystore
        // password when Keystore#load(String, String) gets called and fails when keys inside that keystore have
        // different passwords that the keystore (or no password at all, i.e. some keys unlocked) like in the
        // pkcs12_test123.p12 case; when the keystore password is not provided, BC doesn't try to unlock entries
        // and it doesn't fail, like in the pkcs12_nopass.p12 case.
        // InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123.p12");

        // Use a keystore that shares its keystore password with its entries so that BC doesn't choke
        // Also, locally BC somehow doesn't get registered at all in the Security providers list (BouncyCastleInitializer
        // not executing?)
        InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123_everywhere.p12");

        //when
        MvcResult result = legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "pkcs12_test123_everywhere.p12", "test123", "ec_expired_test123");

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Entry [ec_expired_test123] has been successfully added to the keystore.\"", content);
    }

    @Test
    public void addKeystoreEntry_keyHavingItsOwnPassword_keepsItsPassword() throws Exception {
        //given
        String initialDecryptPassword = domibusPropertyProvider.getProperty(RSA_DECRYPT_PASSWORD);
        domibusPropertyProvider.setProperty(RSA_DECRYPT_PASSWORD, "123456");
        InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("domains/default/keystores/gateway_keystore_secProf_difPass.p12");

        try {
            //when
            MvcResult result = legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "gateway_keystore_secProf_difPass.p12", "test123", "blue_gw_rsa_decrypt");

            //then
            String content = result.getResponse().getContentAsString();
            Assertions.assertEquals("\"Entry [blue_gw_rsa_decrypt] has been successfully added to the keystore.\"", content);
            KeyStore keyStore = multiDomainCryptoService.getKeyStore(DomainService.DEFAULT_DOMAIN);
            Assertions.assertNotNull(keyStore.getKey("blue_gw_rsa_decrypt", "123456".toCharArray()));
        } finally {
            domibusPropertyProvider.setProperty(RSA_DECRYPT_PASSWORD, initialDecryptPassword);
        }
    }

    @Test
    public void addKeystoreEntry_keystoreHavingAKeyWithItsOwnPassword_keepsTheKeyPasswordInTheKeystoreFile() throws Exception {
        String initialDecryptPassword = domibusPropertyProvider.getProperty(RSA_DECRYPT_PASSWORD);
        Provider initialBouncyCastle = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME);
        int initialBouncyCastlePosition = getProviderPosition(BouncyCastleProvider.PROVIDER_NAME);
        try {
            //given
            registerBouncyCastleFirst();
            domibusPropertyProvider.setProperty(RSA_DECRYPT_PASSWORD, "123456");
            replaceKeyStoreKeepingItsFileContent("gateway_keystore_secProf_difPass.p12");
            InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123_everywhere.p12");

            //when
            legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "pkcs12_test123_everywhere.p12", "test123", "ec_expired_test123");

            //then
            unregisterBouncyCastle();
            KeyStore keystoreFile = loadKeystoreFileWithSun();
            Assertions.assertTrue(keystoreFile.containsAlias("ec_expired_test123"));
            Assertions.assertNotNull(keystoreFile.getKey("blue_gw_rsa_decrypt", "123456".toCharArray()));
        } finally {
            restoreBouncyCastle(initialBouncyCastle, initialBouncyCastlePosition);
            resetInitialStore();
            domibusPropertyProvider.setProperty(RSA_DECRYPT_PASSWORD, initialDecryptPassword);
        }
    }

    /**
     * Registers BouncyCastle as the first security provider, like on Tomcat and Wildfly, because the ITs do not run BouncyCastleInitializer.
     */
    private void registerBouncyCastleFirst() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
        Security.insertProviderAt(new BouncyCastleProvider(), 1);
    }

    /**
     * Removes BouncyCastle from the security providers, whatever its position is.
     * Another IT running before in the same JVM can leave it registered as the first provider.
     */
    private void unregisterBouncyCastle() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
    }

    private void restoreBouncyCastle(Provider initialBouncyCastle, int initialPosition) {
        unregisterBouncyCastle();
        if (initialBouncyCastle != null) {
            Security.insertProviderAt(initialBouncyCastle, initialPosition);
        }
    }

    /**
     * The 1-based position of the provider, or -1 when it is not registered.
     */
    private int getProviderPosition(String providerName) {
        Provider[] providers = Security.getProviders();
        for (int i = 0; i < providers.length; i++) {
            if (providers[i].getName().equals(providerName)) {
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * Replaces the keystore with a file having the name and the password of the current one, so the file is saved as it is.
     */
    private void replaceKeyStoreKeepingItsFileContent(String keystoreFileName) throws IOException {
        byte[] content = Files.readAllBytes(getDefaultDomainKeystorePath(keystoreFileName));
        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_KEYSTORE_NAME, "gateway_keystore.p12", content, "test123", false);
        multiDomainCryptoService.replaceKeyStore(DomainService.DEFAULT_DOMAIN, storeInfo);
    }

    /**
     * Loads the keystore file with SUN, which checks the key passwords like keytool does.
     * BouncyCastle must not be registered before SunJCE, otherwise SUN uses its ciphers and fails to decrypt the file.
     */
    private KeyStore loadKeystoreFileWithSun() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12", "SUN");
        try (InputStream content = Files.newInputStream(getDefaultDomainKeystorePath("gateway_keystore.p12"))) {
            keyStore.load(content, "test123".toCharArray());
        }
        return keyStore;
    }

    private Path getDefaultDomainKeystorePath(String keystoreFileName) {
        return Paths.get(domibusConfigurationService.getConfigLocation(), "domains", DomainService.DEFAULT_DOMAIN.getCode(), KEYSTORES, keystoreFileName);
    }

    @Test
    public void addKeystoreEntry_missingInSource() throws Exception {
        //given
        String nonExistingSourceAlias = "missingInSourceKeystore";
        ResultMatcher clientError = status().is4xxClientError();
        InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123_everywhere.p12");

        //when
        MvcResult result = legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "pkcs12_test123_everywhere.p12", "test123", nonExistingSourceAlias, clientError);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertTrue(content.contains("The entry under alias [missingInSourceKeystore] is either not a private key entry or is missing from the source keystore"));
    }

    @Test
    public void addKeystoreEntry_alreadyPresentInDestination() throws Exception {
        //given
        String existingInDestinationAlias = "red_gw";
        InputStream sourceKeystore = CertificateTestUtils.getKeystoreContent("keystores/pkcs12_test123.p12");

        //when
        MvcResult result = legacyRestUtil.addEntryToStore(TEST_ENDPOINT_ADD, sourceKeystore, "pkcs12_test123.p12", "test123", existingInDestinationAlias);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertTrue(content.contains("The entry under alias [red_gw] was not added to the Domibus KeyStore most probably because it already contains the same alias."));
    }

    @Test
    public void removeKeystoreEntry() throws Exception {
        //when
        MvcResult result = legacyRestUtil.deleteEntryFromStore(TEST_ENDPOINT_DELETE, "blue_gw");

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Entry [blue_gw] has been successfully removed from the keystore.\"", content);
    }
}
