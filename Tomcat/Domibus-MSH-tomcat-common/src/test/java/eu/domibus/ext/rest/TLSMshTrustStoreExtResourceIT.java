package eu.domibus.ext.rest;

import eu.domibus.ext.rest.util.LegacyRestUtil;
import eu.domibus.ext.rest.util.RestUtil;
import org.hamcrest.MatcherAssert;
import org.hamcrest.core.StringContains;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.InputStream;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * @author François Gautier
 * @since 5.0
 * <p>
 * Pay attention with using gateway_truststore.jks because it will be overridden by 'uploadTruststore'
 */
public class TLSMshTrustStoreExtResourceIT extends TrustStoreExtResourceBaseIT {

    public static final String TEST_ENDPOINT_RESOURCE = "/ext/tlstruststore";
    public static final String TEST_ENDPOINT_DOWNLOAD = TEST_ENDPOINT_RESOURCE + "/download";
    public static final String TEST_ENDPOINT_ENTRIES = TEST_ENDPOINT_RESOURCE + "/entries";
    public static final String TEST_ENDPOINT_ADD = TEST_ENDPOINT_RESOURCE + "/entries";
    public static final String TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES = TEST_ENDPOINT_RESOURCE + "/certificates";
    public static final String TEST_ENDPOINT_DELETE = TEST_ENDPOINT_RESOURCE + "/entries/{alias}";
    public static final String TEST_ENDPOINT_DELETE_WITH_SECURITY_PROFILES = TEST_ENDPOINT_RESOURCE + "/certificates/{partyName:.+}";

    @BeforeEach
    public void before() throws Exception {
        super.setUp();
        restUtil = new RestUtil(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD, mockMvc);
        legacyRestUtil = new LegacyRestUtil(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD, mockMvc);
    }

    @Test
    public void uploadTrustStore() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = uploadTrustStore("keystores/gateway_truststore2.jks", "gateway_truststore2.jks", TEST_ENDPOINT_RESOURCE);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"TLS truststore file has been successfully replaced.\"", content);
    }

    @Test
    public void downloadTrustStore() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = downloadTrustStore(TEST_ENDPOINT_DOWNLOAD);

        // then
        String content = result.getResponse().getContentAsString();
        Assertions.assertNotNull(content);
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_USERNAME, roles = {"ADMIN"})
    public void downloadTrustStoreContainsExpectedFilename() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = downloadTrustStore(TEST_ENDPOINT_DOWNLOAD);

        //then
        String contentDisposition = result.getResponse().getHeader("Content-Disposition");
        Assertions.assertNotNull(contentDisposition);
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString("attachment; filename=TLS.MSH.truststore"));
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString(".jks"));
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_USERNAME, roles = {"ADMIN"})
    public void getEntries() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = getTrustStoreEntries(TEST_ENDPOINT_ENTRIES);

        //then
        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("blue_gw"));
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_USERNAME, roles = {"ADMIN"})
    public void uploadTrustStoreMissingPassword() throws Exception {
        final String name = "keystores/default.jks";
        final String originalFilename = "default.jks";

        MvcResult result;
        try (InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream(name)) {
            MockMultipartFile multiPartFile = getMultiPartFile(originalFilename, resourceAsStream);

            result = mockMvc.perform(multipart(TEST_ENDPOINT_RESOURCE)
                            .file(multiPartFile)
                            .param("password", "")
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().is4xxClientError())
                    .andReturn();
        }

        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("Failed to upload the truststoreFile file since its password was empty."));
    }

    @Test
    public void downloadTrustStoreContainsExpectedFilename() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = downloadTrustStore(TEST_ENDPOINT_DOWNLOAD);

        //then
        String contentDisposition = result.getResponse().getHeader("Content-Disposition");
        Assertions.assertNotNull(contentDisposition);
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString("attachment; filename=TLS.MSH.truststore"));
        MatcherAssert.assertThat(contentDisposition, StringContains.containsString(".jks"));
    }

    @Test
    public void getEntries() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = getTrustStoreEntries(TEST_ENDPOINT_ENTRIES);

        //then
        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("blue_gw"));
    }

    @Test
    public void uploadTrustStoreMissingPassword() throws Exception {
        final String name = "keystores/default.jks";
        final String originalFilename = "default.jks";

        MvcResult result;
        try (InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream(name)) {
            MockMultipartFile multiPartFile = getMultiPartFile(originalFilename, resourceAsStream);

            result = mockMvc.perform(multipart(TEST_ENDPOINT_RESOURCE)
                            .file(multiPartFile)
                            .param("password", "")
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().is4xxClientError())
                    .andReturn();
        }

        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("Failed to upload the truststoreFile file since its password was empty."));
    }

    @Test
    public void add() throws Exception {
        //given
        uploadTrustStore("keystores/gateway_truststore2.jks", "gateway_truststore2.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = legacyRestUtil.addCertificateToStore(TEST_ENDPOINT_ADD);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully added to the TLS truststore.\"", content);
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_USERNAME, roles = {"ADMIN"})
    public void addCertificateMissingAlias() throws Exception {
        //given
        uploadTrustStore("keystores/gateway_truststore2.jks", "gateway_truststore2.jks", TEST_ENDPOINT_RESOURCE);

        MvcResult result;
        try (InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream("keystores/red_gw.cer")) {
            MockMultipartFile multiPartFile = getMultiPartFile("red_gw.cer", resourceAsStream);

            result = mockMvc.perform(multipart(TEST_ENDPOINT_ADD)
                            .file(multiPartFile)
                            .param("alias", "")
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().is4xxClientError())
                    .andReturn();
        }

        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("Please provide an alias for the certificate."));
    }

    @Test
    public void addCertificateMissingAlias() throws Exception {
        //given
        uploadTrustStore("keystores/gateway_truststore2.jks", "gateway_truststore2.jks", TEST_ENDPOINT_RESOURCE);

        MvcResult result;
        try (InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream("keystores/red_gw.cer")) {
            MockMultipartFile multiPartFile = getMultiPartFile("red_gw.cer", resourceAsStream);

            result = mockMvc.perform(multipart(TEST_ENDPOINT_ADD)
                            .file(multiPartFile)
                            .param("alias", "")
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().is4xxClientError())
                    .andReturn();
        }

        String content = result.getResponse().getContentAsString();
        MatcherAssert.assertThat(content, StringContains.containsString("Forbidden characters found in the parameter"));
    }

    @Test
    public void addWithSecurityProfiles() throws Exception {
        //given
        uploadTrustStore("keystores/gateway_truststore2.jks", "gateway_truststore2.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = restUtil.addCertificateToStore(TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully added to the TLS truststore.\"", content);
    }

    @Test
    public void delete() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);

        //when
        MvcResult result = legacyRestUtil.deleteCertificateFromStore(TEST_ENDPOINT_DELETE);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [blue_gw] has been successfully removed from the [TLS.MSH.truststore].\"", content);
    }

    @Test
    public void deleteWithSecurityProfiles() throws Exception {
        //given
        uploadTrustStore("keystores/default.jks", "default.jks", TEST_ENDPOINT_RESOURCE);
        restUtil.addCertificateToStore(TEST_ENDPOINT_ADD_WITH_SECURITY_PROFILES);

        //when
        MvcResult result = restUtil.deleteCertificateFromStore(TEST_ENDPOINT_DELETE_WITH_SECURITY_PROFILES);

        //then
        String content = result.getResponse().getContentAsString();
        Assertions.assertEquals("\"Certificate [red_gw] has been successfully removed from the [TLS.MSH.truststore].\"", content);
    }
}
