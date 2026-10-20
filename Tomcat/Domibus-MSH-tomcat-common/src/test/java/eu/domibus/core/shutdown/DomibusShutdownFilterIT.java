package eu.domibus.core.shutdown;

import eu.domibus.AbstractTomcatTestIT;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.filter.DelegatingFilterProxy;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the Spring-resolved HTTP admission filter and real REST controller through MockMvc.
 * CXF paths verify rejection before dispatch; MockMvc does not run the CXF servlet.
 * The shutdown signal is isolated so the shared application remains available to other integration tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownFilterIT extends AbstractTomcatTestIT {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private DomibusShutdownFilter domibusShutdownFilter;

    private DomibusShutdownFilter shutdownFilterTarget;

    private DomibusShutdownService originalDomibusShutdownService;

    private DomibusShutdownService domibusShutdownService;

    private MockMvc mockMvc;

    @BeforeEach
    void prepareHttpAdmission() {
        shutdownFilterTarget = AopTestUtils.getUltimateTargetObject(domibusShutdownFilter);
        originalDomibusShutdownService = (DomibusShutdownService) ReflectionTestUtils.getField(
                shutdownFilterTarget, "domibusShutdownService");
        domibusShutdownService = new DomibusShutdownService(webApplicationContext.getEnvironment());
        ReflectionTestUtils.setField(shutdownFilterTarget, "domibusShutdownService", domibusShutdownService);
        DefaultMockMvcBuilder builder = httpRequestsWithShutdownFilter();
        mockMvc = builder.build();
    }

    @AfterEach
    void restoreSharedShutdownFilter() {
        if (originalDomibusShutdownService != null) {
            ReflectionTestUtils.setField(shutdownFilterTarget, "domibusShutdownService", originalDomibusShutdownService);
        }
    }

    @Test
    void runningRequestReachesTheUiRestController() throws Exception {
        MockHttpServletRequestBuilder request = get("/rest/public/application/title");

        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Domibus")));
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /services/msh",
            "POST, /services/msh",
            "GET, /services/wsplugin?wsdl",
            "GET, /rest/public/application/title",
            "GET, /rest/internal/admin/pmode/current",
            "GET, /ext/monitoring/application/status"
    })
    void stoppingRejectsNewRequestsBeforeDispatch(String method, String path) throws Exception {
        domibusShutdownService.beginShutdown();
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        MockHttpServletRequestBuilder request = request(httpMethod, path);

        MvcResult result = mockMvc.perform(request)
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist("Retry-After"))
                .andReturn();

        assertNull(result.getHandler(), "A rejected request must not reach a controller");
        String errorMessage = result.getResponse().getErrorMessage();
        assertNotNull(errorMessage);
        assertTrue(errorMessage.contains("retry"));
    }

    @Test
    void admittedRequestFinishesInTheControllerWhileLaterRequestsAreRejected() throws Exception {
        // Trigger shutdown after admission, while the accepted request still has controller work to perform.
        Filter startShutdownAfterAdmission = (request, response, chain) -> {
            domibusShutdownService.beginShutdown();
            chain.doFilter(request, response);
        };
        DefaultMockMvcBuilder builder = httpRequestsWithShutdownFilter();
        builder.addFilters(startShutdownAfterAdmission);
        MockMvc acceptedRequestMvc = builder.build();
        MockHttpServletRequestBuilder acceptedRequest = get("/rest/public/application/title");

        acceptedRequestMvc.perform(acceptedRequest)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Domibus")));

        assertTrue(domibusShutdownService.isStopping());
        MockHttpServletRequestBuilder laterRequest = get("/rest/public/application/title");
        mockMvc.perform(laterRequest).andExpect(status().isServiceUnavailable());
    }

    private DefaultMockMvcBuilder httpRequestsWithShutdownFilter() {
        DelegatingFilterProxy delegatingFilterProxy = new DelegatingFilterProxy(
                "domibusShutdownFilter", webApplicationContext);
        DefaultMockMvcBuilder builder = MockMvcBuilders.webAppContextSetup(webApplicationContext);
        builder.addFilter(delegatingFilterProxy, "/*");
        return builder;
    }
}
