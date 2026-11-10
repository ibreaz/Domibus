package eu.domibus.web.rest;

import com.fasterxml.jackson.core.type.TypeReference;
import eu.domibus.core.spring.DomibusSessionConfiguration;
import eu.domibus.web.rest.ro.UserRO;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.session.Session;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthenticationResourceIT extends BaseResourceIT {

    @Autowired
    private SessionRepositoryFilter<? extends Session> springSessionRepositoryFilter;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private CookieSerializer cookieSerializer;

    @BeforeEach
    public void setUp() {
        super.setUp(DomibusHttpSessionStrategy.SHARED_SESSION);
    }

    @Test
    void logInAndOut() throws Exception {
        MvcResult result = loginWithAdmin();

        String content = result.getResponse().getContentAsString();
        UserRO user = objectMapper.readValue(content, UserRO.class);
        Assertions.assertEquals(TEST_ADMIN_USERNAME, user.getUsername());

        logout();
    }

    @Test
    void getCurrentUser() throws Exception {
        MvcResult result1 = mockMvc.perform(get("/rest/internal/user/security/user")
                        .with(csrf())
                )
                .andReturn();

        String content = result1.getResponse().getContentAsString();
        Assertions.assertEquals(StringUtils.EMPTY, content);

        MvcResult result2 = loginWithAdmin();
        String content2 = result2.getResponse().getContentAsString();
        UserRO user1 = objectMapper.readValue(content2, new TypeReference<UserRO>() {});

        MvcResult result3 = mockMvc.perform(get("/rest/internal/user/security/user")
                        .with(csrf())
                )
                .andReturn();
        String content3 = result3.getResponse().getContentAsString();
        UserRO user2 = objectMapper.readValue(content3, new TypeReference<UserRO>() {});

        Assertions.assertEquals(user1.getUsername(), user2.getUsername());
    }

    protected void logout() throws Exception {
        mockMvc.perform(delete("/rest/internal/user/security/authentication")
                        .with(csrf())
                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();
    }

    @Test
    void sessionTimeoutConfigurationAndSlidingExpiration() throws Exception {
        // Include springSessionRepositoryFilter before springSecurity() so MockMvc persists and updates sessions via JdbcIndexedSessionRepository
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(springSessionRepositoryFilter)
                .apply(springSecurity())
                .build();

        MvcResult loginResult = loginWithAdmin();
        Cookie sessionCookie = loginResult.getResponse().getCookie(DomibusSessionConfiguration.SESSION_COOKIE_NAME);
        Assertions.assertNotNull(sessionCookie);

        MockHttpServletRequest cookieRequest = new MockHttpServletRequest();
        cookieRequest.setCookies(sessionCookie);
        List<String> sessionIds = cookieSerializer.readCookieValues(cookieRequest);
        Assertions.assertEquals(1, sessionIds.size());

        String sessionId = sessionIds.get(0);
        Session session = sessionRepository.findById(sessionId);
        Assertions.assertNotNull(session);

        Assertions.assertAll(
                () -> Assertions.assertEquals(-1, sessionCookie.getMaxAge(),
                        "JSESSIONID cookie must be a session cookie without a fixed Max-Age at login"),
                () -> Assertions.assertEquals(Duration.ofMinutes(60), session.getMaxInactiveInterval(),
                        "JdbcIndexedSessionRepository must apply domibus.ui.session.timeout")
        );

        Instant initialLastAccessedTime = session.getLastAccessedTime();
        Thread.sleep(50);

        mockMvc.perform(get("/rest/internal/user/security/user/connected")
                        .cookie(sessionCookie))
                .andExpect(status().is2xxSuccessful());

        Session updatedSession = sessionRepository.findById(sessionId);
        Assertions.assertNotNull(updatedSession);
        Assertions.assertTrue(updatedSession.getLastAccessedTime().isAfter(initialLastAccessedTime),
                "Authenticated activity must slide the session lastAccessedTime forward");
    }
}
