package eu.domibus.web.rest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConsoleEntryPointSecurityIT extends BaseResourceIT {

    @BeforeEach
    public void setUp() {
        super.setUp();
    }

    @Test
    void anonymousRootRequestRedirectsToConsoleAndPreservesQuery() throws Exception {
        mockMvc.perform(get("/domibus/").contextPath("/domibus").queryParam("lang", "ro"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/domibus/console/index.html?lang=ro"));
    }

    @Test
    void anonymousConsoleRequestRedirectsToIndex() throws Exception {
        mockMvc.perform(get("/domibus/console").contextPath("/domibus"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/domibus/console/index.html"));
    }

    @Test
    void anonymousAdministrativeRequestRemainsForbidden() throws Exception {
        mockMvc.perform(get("/domibus/rest/internal/admin/user/users").contextPath("/domibus"))
                .andExpect(status().isForbidden());
    }
}
