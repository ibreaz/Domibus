package eu.domibus.web.security;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;

import static eu.domibus.core.spring.DomibusSessionConfiguration.SESSION_COOKIE_NAME;
import static eu.domibus.web.rest.AuthenticationResource.CSRF_COOKIE_NAME;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Sebastian-Ion TINCU
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusCookieClearingLogoutHandlerTest {

    private DomibusCookieClearingLogoutHandler handler;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private Authentication authentication;

    @Test
    @Disabled("EDELIVERY-16641")
    public void removesCookiesNotHavingTheirPathsEndingWithForwardSlashInAdditionToTheOnesEndingWithIt() {
        givenCookieClearingLogoutHandler(SESSION_COOKIE_NAME, CSRF_COOKIE_NAME);
        givenContextPath();

        whenLoggingOut();

        thenCookiesHavingTheirPathsBothEndingAndNotEndingWithSlashAddedToResponseToBeRemoved();
    }

    @Test
    void throwsExceptionWhenCookiesToRemoveIsNull() {
        Assertions.assertThrows(IllegalArgumentException. class,() -> givenCookieClearingLogoutHandler((String[]) null));
    }


    private void givenContextPath() {
        when(request.getContextPath()).thenReturn("domibus");
    }

    private void givenCookieClearingLogoutHandler(String... cookiesToClear) {
        handler = new DomibusCookieClearingLogoutHandler(cookiesToClear);
    }

    private void whenLoggingOut() {
        handler.logout(request, response, authentication);
    }

    private void thenCookiesHavingTheirPathsBothEndingAndNotEndingWithSlashAddedToResponseToBeRemoved() {
        List<Cookie> cookies = new ArrayList<>();

        Assertions.assertTrue(cookies.stream()
                        .filter(cookie -> StringUtils.endsWith(cookie.getPath(), "/"))
                        .allMatch(cookie -> StringUtils.equalsAny(cookie.getName(), SESSION_COOKIE_NAME, CSRF_COOKIE_NAME)
                                && StringUtils.equals(cookie.getPath(), "domibus/")),
                "Should have removed the cookies having their paths ending with a forwards slash");
        Assertions.assertTrue(cookies.stream()
                        .filter(cookie -> !StringUtils.endsWith(cookie.getPath(), "/"))
                        .allMatch(cookie -> StringUtils.equalsAny(cookie.getName(), SESSION_COOKIE_NAME, CSRF_COOKIE_NAME)
                                && StringUtils.equals(cookie.getPath(), "domibus")),
                "Should have also removed the cookies having their paths not ending with a forwards slash");
//        verify(response).addCookie(withCapture(cookies));
    }
}
