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
import eu.domibus.web.rest.DomibusHttpSessionStrategy;
import org.hamcrest.MatcherAssert;
import org.hamcrest.core.StringContains;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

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
    public static final String TEST_ENDPOINT_ADD = TEST_ENDPOINT_RESOURCE + "/entries";
    public static final String TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES = TEST_ENDPOINT_RESOURCE + "/certificates";
    public static final String TEST_ENDPOINT_DELETE = TEST_ENDPOINT_RESOURCE + "/entries/{alias}";
    public static final String TEST_ENDPOINT_DELETE_WITH_SECURITY_PROFILES = TEST_ENDPOINT_RESOURCE + "/certificates/{partyName:.+}";

    private static final String KEYSTORES = "keystores";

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
            KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_KEYSTORE_NAME, "gateway_keystore.p12", content, "test123");
            multiDomainCryptoService.replaceKeyStore(domain, storeInfo);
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
    public void add() throws Exception {
        //given
        uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = legacyRestUtil.addCertificateToStore(TEST_ENDPOINT_ADD);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully added to the keystore.\"", content);
    }

    @Test
    public void addWithSecurityProfiles() throws Exception {
        //given
        uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = restUtil.addCertificateToStore(TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully added to the keystore.\"", content);
    }

    @Test
    public void delete() throws Exception {
        //given
        uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = legacyRestUtil.deleteCertificateFromStore(TEST_ENDPOINT_DELETE);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [blue_gw] has been successfully removed from the keystore.\"", content);
    }

    @Test
    public void deleteWithSecurityProfiles() throws Exception {
        //given
        uploadStore("keystores/gateway_keystore2.p12", "gateway_keystore2.p12", TEST_ENDPOINT_RESOURCE);

        try {
            restUtil.addCertificateToStore(TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES);
        } catch (SameResourceCryptoException e) {
            LOG.debug("Certificate already exists in keystore", e);
        }

        //when
        MvcResult result = restUtil.deleteCertificateFromStore(TEST_ENDPOINT_DELETE_WITH_SECURITY_PROFILES);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully removed from the keystore.\"", content);
    }
}
