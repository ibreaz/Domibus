package eu.domibus.web.rest;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashSet;
import java.util.Set;

import static eu.domibus.core.spring.DomibusSessionConfiguration.SESSION_COOKIE_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JdbcSessionAuthenticationIT extends BaseResourceIT {

    @Autowired
    @Qualifier("springSessionRepositoryFilter")
    private Filter sessionRepositoryFilter;

    @Autowired
    private FindByIndexNameSessionRepository<? extends Session> sessions;

    @BeforeEach
    void configureSessionFilter() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(sessionRepositoryFilter)
                .apply(springSecurity())
                .build();
    }

    @Test
    void loginPersistsSessionAndLogoutInvalidatesItAfterCsrfValidation() throws Exception {
        Set<String> existingSessions = new HashSet<>(sessions.findByPrincipalName(TEST_ADMIN_USERNAME).keySet());
        try {
            MvcResult login = loginWithAdmin();
            Cookie sessionCookie = login.getResponse().getCookie(SESSION_COOKIE_NAME);
            Cookie csrfCookie = login.getResponse().getCookie(CSRF_COOKIE_NAME);
            assertNotNull(sessionCookie);
            assertNotNull(csrfCookie);

            Set<String> createdSessions = new HashSet<>(sessions.findByPrincipalName(TEST_ADMIN_USERNAME).keySet());
            createdSessions.removeAll(existingSessions);
            assertEquals(1, createdSessions.size());
            String sessionId = createdSessions.iterator().next();
            Session persistedSession = sessions.findById(sessionId);
            assertNotNull(persistedSession);
            SecurityContext savedContext = persistedSession.getAttribute(SPRING_SECURITY_CONTEXT_KEY);
            assertNotNull(savedContext);
            assertEquals(TEST_ADMIN_USERNAME, savedContext.getAuthentication().getName());

            // No MockHttpSession is shared; subsequent requests supply only the session cookie.
            MvcResult currentUser = mockMvc.perform(get("/rest/internal/user/security/user").cookie(sessionCookie))
                    .andExpect(status().isOk()).andReturn();
            assertEquals(TEST_ADMIN_USERNAME, objectMapper.readTree(currentUser.getResponse().getContentAsString()).get("username").asText());

            mockMvc.perform(delete("/rest/internal/user/security/authentication").cookie(sessionCookie))
                    .andExpect(status().isForbidden());
            assertNotNull(sessions.findById(sessionId));

            mockMvc.perform(delete("/rest/internal/user/security/authentication")
                            .cookie(sessionCookie, csrfCookie).header(CSRF_HEADER_NAME, csrfCookie.getValue()))
                    .andExpect(status().is2xxSuccessful());
            assertNull(sessions.findById(sessionId));
            mockMvc.perform(get("/rest/internal/admin/user/users").cookie(sessionCookie))
                    .andExpect(status().isForbidden());
        } finally {
            sessions.findByPrincipalName(TEST_ADMIN_USERNAME).keySet().stream()
                    .filter(id -> !existingSessions.contains(id)).forEach(sessions::deleteById);
        }
    }
}
