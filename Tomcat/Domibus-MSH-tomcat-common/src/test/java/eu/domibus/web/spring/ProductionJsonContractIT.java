package eu.domibus.web.spring;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import eu.domibus.web.converter.CustomMappingJackson2HttpMessageConverter;
import eu.domibus.web.rest.BaseResourceIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductionJsonContractIT extends BaseResourceIT {

    private static final String UI_JSON_PREFIX = ")]}',\n";

    // Restore the production factory only in this test context; other ITs intentionally omit the prefix.
    @TestBean(name = "customMappingJackson2HttpMessageConverter", methodName = "productionConverter", enforceOverride = true)
    private CustomMappingJackson2HttpMessageConverter converter;

    static CustomMappingJackson2HttpMessageConverter productionConverter() {
        return new DomibusWebConfiguration().customMappingJackson2HttpMessageConverter();
    }

    @BeforeEach
    void configureMockMvc() {
        super.setUp();
    }

    @Test
    void adminConsoleResponseRetainsProductionJsonPrefix() throws Exception {
        MvcResult result = mockMvc.perform(get("/rest/internal/admin/user/roles")
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andReturn();

        String body = result.getResponse().getContentAsString();
        assertTrue(body.startsWith(UI_JSON_PREFIX));
        List<String> roles = objectMapper.readValue(body.substring(UI_JSON_PREFIX.length()), new TypeReference<>() {});
        assertTrue(roles.containsAll(List.of("ROLE_USER", "ROLE_ADMIN")));
    }

    @Test
    void externalApiResponseRemainsUnprefixedJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/ext/diagnostics/version")
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.startsWith(UI_JSON_PREFIX));
        JsonNode versionInfo = objectMapper.readTree(body);
        assertFalse(versionInfo.path("artifactName").asText().isBlank());
        assertFalse(versionInfo.path("artifactVersion").asText().isBlank());
    }
}
