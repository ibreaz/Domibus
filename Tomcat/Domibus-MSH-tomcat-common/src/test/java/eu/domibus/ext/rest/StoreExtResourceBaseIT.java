package eu.domibus.ext.rest;

import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.ext.rest.util.LegacyRestUtil;
import eu.domibus.ext.rest.util.RestUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.CertificateTestUtils;
import eu.domibus.web.rest.BaseResourceIT;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.Enumeration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * @author Lucian Furca
 * @since 5.2
 *
 * Base class containing common functionality for the store (truststore, TLS truststore and keystore) IT tests
 */
public abstract class StoreExtResourceBaseIT extends BaseResourceIT {
    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(StoreExtResourceBaseIT.class);

    protected RestUtil restUtil;

    protected LegacyRestUtil legacyRestUtil;

    protected MvcResult downloadStore(String downloadEndpoint) throws Exception {
        return mockMvc.perform(get(downloadEndpoint)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD)))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
    }

    protected MvcResult getStoreEntries(String entriesEndpoint) throws Exception {
        return mockMvc.perform(get(entriesEndpoint)
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD)))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
    }


    protected MvcResult uploadStore(String name, String originalFilename, String uploadEndpoint) throws Exception {
        return uploadStore(name, originalFilename, uploadEndpoint, CertificateHelper.StoreType.PKCS12.name(), "test123");
    }

    protected MvcResult uploadStore(String name, String originalFilename, String uploadEndpoint, String type, String password) throws Exception {
        KeyStore keystore = CertificateTestUtils.loadKeyStoreFromFile(name, password, type);
        LOG.info("upload store with aliases [{}]", getAliases(keystore));

        MvcResult result;
        try (InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream(name)) {
            MockMultipartFile multiPartFile = getMultiPartFile(originalFilename, resourceAsStream);

            result = mockMvc.perform(multipart(uploadEndpoint)
                            .file(multiPartFile)
                            .param("password", password)
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().is2xxSuccessful())
                    .andReturn();
        }
        return result;
    }

    protected static String getAliases(KeyStore keystore) throws KeyStoreException {
        StringBuilder stringBuilder = new StringBuilder();
        Enumeration<String> aliases = keystore.aliases();
        while (aliases.hasMoreElements()) {
            stringBuilder.append(aliases.nextElement()).append(",");
        }
        return stringBuilder.substring(0, stringBuilder.length() - 1);
    }
}
