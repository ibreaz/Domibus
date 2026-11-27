package eu.domibus.ext.rest;

import eu.domibus.web.rest.BaseResourceIT;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.CoreMatchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks which plugin users can call the monitoring status endpoint.
 *
 * @author François Gautier
 * @since 6.0
 */
public class DomibusMonitoringExtResourceIT extends BaseResourceIT {

    public static final String TEST_ENDPOINT_STATUS = "/ext/monitoring/application/status";

    @BeforeEach
    public void setUp() {
        super.setUp();
    }

    @Test
    void getMonitoringDetails_roleUser() throws Exception {
        MvcResult result = mockMvc.perform(get(TEST_ENDPOINT_STATUS)
                        .param("filter", "db")
                        .with(httpBasic(TEST_ROLE_USER_USERNAME, TEST_ROLE_USER_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        MatcherAssert.assertThat(result.getResponse().getContentAsString(), containsString("services"));
    }

    @Test
    void getMonitoringDetails_roleAdmin() throws Exception {
        MvcResult result = mockMvc.perform(get(TEST_ENDPOINT_STATUS)
                        .param("filter", "db")
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        MatcherAssert.assertThat(result.getResponse().getContentAsString(), containsString("services"));
    }

    @Test
    void getMonitoringDetails_noUser() throws Exception {
        mockMvc.perform(get(TEST_ENDPOINT_STATUS))
                .andExpect(status().isForbidden());
    }
}
