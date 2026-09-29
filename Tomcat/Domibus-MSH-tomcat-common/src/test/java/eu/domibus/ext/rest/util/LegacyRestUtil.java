package eu.domibus.ext.rest.util;

import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.InputStream;

import static eu.domibus.AbstractTomcatTestIT.csrfCookie;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * @author Lucian Furca
 * @since 5.2
 *
 * Utility class for the IT tests of Legacy REST API
 */
public class LegacyRestUtil extends RestUtilBase {

    public LegacyRestUtil(String pluginUser, String pluginPassword, MockMvc mockMvc) {
        super(pluginUser, pluginPassword, mockMvc);
    }

    @Override
    public MvcResult addCertificateToStore(String addEndpoint, String alias) throws Exception {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("alias", alias);
        params.add("password", "test123");

        return addCertificateToStore(addEndpoint, params);
    }

    @Override
    public MvcResult deleteEntryFromStore(String deleteEndpoint, String alias) throws Exception {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("alias", alias);

        return deleteEntryFromStore(deleteEndpoint, params, "blue_gw");
    }

    public MvcResult addEntryToStore(String endpoint, InputStream keystoreContent, String keystoreOriginalFileName, String password, String alias) throws Exception {
        return addEntryToStore(endpoint, keystoreContent, keystoreOriginalFileName, password, alias, status().is2xxSuccessful());
    }

    public MvcResult addEntryToStore(String endpoint, InputStream keystoreContent, String keystoreOriginalFileName, String password, String alias, ResultMatcher resultMatcher) throws Exception {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("alias", alias);
        params.add("password", password);

        MockMultipartFile multiPartFile = getMultiPartFile(keystoreOriginalFileName, keystoreContent);
        return  mockMvc.perform(multipart(endpoint)
                        .file(multiPartFile)
                        .params(params)
                        .with(httpBasic(pluginUser, pluginPassword))
                        .with(csrfCookie()))
                .andExpect(resultMatcher)
                .andReturn();
    }
}
