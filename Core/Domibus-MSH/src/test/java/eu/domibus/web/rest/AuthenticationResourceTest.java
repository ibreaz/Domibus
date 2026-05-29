package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainTaskException;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.multitenancy.dao.UserDomainDao;
import eu.domibus.core.user.UserPersistenceService;
import eu.domibus.core.user.UserService;
import eu.domibus.core.user.ui.User;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.DomainRO;
import eu.domibus.web.rest.ro.LoginRO;
import eu.domibus.web.rest.ro.UserRO;
import eu.domibus.web.security.AuthenticationService;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;

import jakarta.servlet.http.Cookie;

import static org.mockito.Mockito.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * @author Thomas Dussart
 * @since 3.3
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class AuthenticationResourceTest {

    @InjectMocks
    AuthenticationResource authenticationResource;

    @Mock
    AuthenticationService authenticationService;

    @Mock
    UserDomainDao userDomainDao;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    UserDomainService userDomainService;

    @Mock
    DomainService domainService;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomibusCoreMapper coreMapper;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    protected UserPersistenceService userPersistenceService;

    @Mock
    private UserService allUserManagementService;

    @Mock
    private UserService userManagementService;

    @Mock
    private AuthUtils authUtils;

    @Mock
    CompositeSessionAuthenticationStrategy compositeSessionAuthenticationStrategy;

    @BeforeEach
    public void setup() {
        // No-op, but can be used for additional setup if needed
    }

    @Test
    public void testWarningWhenDefaultPasswordUsed() {
        User user = new User() {{
            setUserName("user");
            setPassword("user");
        }};
        user.setDefaultPassword(true);
        LoginRO loginRO = new LoginRO();
        loginRO.setUsername("user");
        loginRO.setPassword("user");
        final DomibusUserDetailsImpl domibusUserDetails = new DomibusUserDetailsImpl(user);
        Mockito.when(userDomainService.getDomainForUser(loginRO.getUsername())).thenReturn(DomainService.DEFAULT_DOMAIN.getCode());
        Mockito.when(authenticationService.authenticate("user", "user", DomainService.DEFAULT_DOMAIN.getCode())).thenReturn(domibusUserDetails);

        authenticationResource.authenticate(loginRO, new MockHttpServletResponse(), null);
        verify(domainContextProvider).setCurrentDomainWithValidation(DomainService.DEFAULT_DOMAIN.getCode());
        verify(compositeSessionAuthenticationStrategy).onAuthentication(any(Authentication.class), any(HttpServletRequest.class), any(HttpServletResponse.class));
    }

    @Test
    public void testGetCurrentDomain() {
        final DomainRO domainRO = new DomainRO();
        domainRO.setCode(DomainService.DEFAULT_DOMAIN.getCode());
        domainRO.setName(DomainService.DEFAULT_DOMAIN.getName());
        Mockito.when(domainContextProvider.getCurrentDomainSafely()).thenReturn(DomainService.DEFAULT_DOMAIN);
        Mockito.when(coreMapper.domainToDomainRO(DomainService.DEFAULT_DOMAIN)).thenReturn(domainRO);

        final DomainRO result = authenticationResource.getCurrentDomain();
        Assertions.assertEquals(domainRO, result);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testExceptionInSetCurrentDomain() {
        Mockito.doThrow(new DomainTaskException("")).when(authenticationService).changeDomain("");
        Assertions.assertThrows(DomainTaskException.class, () -> authenticationResource.setCurrentDomain(""));
    }

    @Test
    public void testLogout_PrincipalExists() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Authentication authentication = Mockito.mock(Authentication.class);
        CookieClearingLogoutHandler cookieClearingLogoutHandler = Mockito.mock(CookieClearingLogoutHandler.class);
        SecurityContextLogoutHandler securityContextLogoutHandler = Mockito.mock(SecurityContextLogoutHandler.class);

        CookieClearingLogoutHandler cookieClearingLogoutHandler1 = new CookieClearingLogoutHandler("JSESSIONID", "XSRF-TOKEN");
        SecurityContextLogoutHandler securityContextLogoutHandler1 = new SecurityContextLogoutHandler();
        cookieClearingLogoutHandler1.logout(request, response, null);
        securityContextLogoutHandler1.logout(request, response, authentication);
        when(securityContext.getAuthentication()).thenReturn(authentication);
        when(request.getContextPath()).thenReturn("contextPath");
        when(authentication.getName()).thenReturn("authName");

        //tested method
        authenticationResource.logout(request, response);
        verify(response).addCookie(any(Cookie.class));
    }

    @Test
    public void testHandleAccountStatusException() {
        AccountStatusException ex = new AccountExpiredException("TEST");
        Mockito.when(errorHandlerService.createResponse(ex, HttpStatus.FORBIDDEN)).thenReturn(null);
        authenticationResource.handleAccountStatusException(ex);
        Mockito.verify(errorHandlerService).createResponse(ex, HttpStatus.FORBIDDEN);
    }

    @Test
    public void testHandleAuthenticationException() {
        AuthenticationException ex = new AccountExpiredException("TEST");
        Mockito.when(errorHandlerService.createResponse(ex, HttpStatus.FORBIDDEN)).thenReturn(null);
        authenticationResource.handleAuthenticationException(ex);
        Mockito.verify(errorHandlerService).createResponse(ex, HttpStatus.FORBIDDEN);
    }
}
