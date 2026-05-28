package eu.domibus.core.security;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.DomibusUserDetails;
import eu.domibus.api.security.functions.AuthenticatedProcedure;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.*;
import java.util.function.Consumer;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author François Gautier
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class AuthUtilsImplTest {

    public static final String STRING = "TEST";
    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected Authentication authentication;

    @Mock
    protected SecurityContext securityContext;

    @InjectMocks
    private AuthUtilsImpl authUtilsImpl;

    @Test
    public void getOriginalUserFromSecurityContext_user() {
        
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.<Collection<? extends GrantedAuthority>>when(authentication.getAuthorities())
                    .thenReturn(Collections.singletonList(new SimpleGrantedAuthority(AuthRole.ROLE_USER.name())));
            Mockito.when(authentication.getPrincipal()).thenReturn(STRING);
            Mockito.when(authentication.getName()).thenReturn("authenticationName");
            assertEquals(STRING, authUtilsImpl.getOriginalUserWithUnsecureLoginAllowed());
        }
    }

    @Test
    public void getOriginalUserFromSecurityContext_superAdmin() {
        
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.<Collection<? extends GrantedAuthority>>when(authentication.getAuthorities())
                    .thenReturn(Collections.singletonList(new SimpleGrantedAuthority(AuthRole.ROLE_AP_ADMIN.name())));
            Mockito.when(authentication.getName()).thenReturn("authenticationName");
            assertNull(authUtilsImpl.getOriginalUserWithUnsecureLoginAllowed());
        }
    }

    @Test
    public void getOriginalUserFromSecurityContext_admin() {
        
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.<Collection<? extends GrantedAuthority>>when(authentication.getAuthorities())
                    .thenReturn(Collections.singletonList(new SimpleGrantedAuthority(AuthRole.ROLE_ADMIN.name())));
            Mockito.when(authentication.getName()).thenReturn("authenticationName");
            assertNull(authUtilsImpl.getOriginalUserWithUnsecureLoginAllowed());
        }
    }

    @Test
    void getOriginalUserFromSecurityContext_noAuth() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            Assertions.assertThrows(AuthenticationException.class, () -> authUtilsImpl.getOriginalUserWithUnsecureLoginAllowed());
        }
    }

    @Test
    void getOriginalUserFromSecurityContext_noContext() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            Assertions.assertThrows(AuthenticationException.class, () -> authUtilsImpl.getOriginalUserWithUnsecureLoginAllowed());
        }
    }

    @Test
    public void getOriginalUserFromSecurityContext_unsecureLoginAllowed() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).isUnsecureLoginAllowed();
        assertNull(spyAuthUtils.getOriginalUserWithUnsecureLoginAllowed());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getUserDetails_noAuth() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            assertNull(authUtilsImpl.getUserDetails());
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getUserDetails_noContext() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            assertNull(authUtilsImpl.getUserDetails());
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getUserDetails_noUserDetails() {
        
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.when(authentication.getPrincipal()).thenReturn(null);
            assertNull(authUtilsImpl.getUserDetails());
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getUserDetails() {
        Authentication authentication = Mockito.mock(Authentication.class);
        DomibusUserDetailsImpl userDetails = Mockito.mock(DomibusUserDetailsImpl.class);
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(authUtilsImpl.isUnsecureLoginAllowed()).thenReturn(false);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.when(authentication.getPrincipal()).thenReturn(userDetails);
            assertEquals(userDetails, authUtilsImpl.getUserDetails());
        }
    }

    @Test
    public void getAuthenticatedUser_noAuth() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            assertNull(authUtilsImpl.getAuthenticatedUser());
        }
    }

    @Test
    public void getAuthenticatedUser_noContext() {
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(null);
            assertNull(authUtilsImpl.getAuthenticatedUser());
        }
    }

    @Test
    public void isUnsecureLoginAllowed() {
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED)).thenReturn(true);
        assertTrue(authUtilsImpl.isUnsecureLoginAllowed());
    }

    @Test
    public void isUnsecureLoginAllowed_multitenant() {
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        assertFalse(authUtilsImpl.isUnsecureLoginAllowed());
    }


    @Test
    public void isSuperAdmin() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).checkAdminRights(AuthRole.ROLE_AP_ADMIN);
        assertTrue(spyAuthUtils.isSuperAdmin());
    }

    @Test
    public void isAdmin() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).checkAdminRights(AuthRole.ROLE_ADMIN);
        assertTrue(spyAuthUtils.isAdmin());
    }

    @Test
    public void hasUserOrAdminRole_ok() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(false).when(spyAuthUtils).isAdmin();
        Mockito.doReturn(false).when(spyAuthUtils).isSuperAdmin();
        Mockito.doReturn("TEST_USER").when(spyAuthUtils).getOriginalUserWithUnsecureLoginAllowed();
        spyAuthUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
    }

    @Test
    void hasUserOrAdminRole_blankUser() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(false).when(spyAuthUtils).isAdmin();
        Mockito.doReturn(false).when(spyAuthUtils).isSuperAdmin();
        Mockito.doReturn("").when(spyAuthUtils).getOriginalUserWithUnsecureLoginAllowed();
        Assertions.assertThrows(AuthenticationException.class, spyAuthUtils::checkHasAdminRoleOrUserRoleWithOriginalUser);
    }

    @Test
    public void hasUserOrAdminRole_isSuperAdmin() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(false).when(spyAuthUtils).isAdmin();
        Mockito.doReturn(true).when(spyAuthUtils).isSuperAdmin();
        spyAuthUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
    }

    @Test
    public void hasUserOrAdminRole_isAdmin() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).isAdmin();
        spyAuthUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
    }

    @Test
    public void setAuthenticationToSecurityContextWithRole() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            authUtilsImpl.setAuthenticationToSecurityContext("user", "pwd", AuthRole.ROLE_USER);
            Mockito.verify(securityContext).setAuthentication(Mockito.argThat(authentication -> {
                assertThat(authentication.getCredentials(), is("pwd"));
                assertThat(authentication.getPrincipal(), is("user"));
                assertThat(authentication.getAuthorities().size(), is(1));
                SimpleGrantedAuthority simpleGrantedAuthority = (SimpleGrantedAuthority) authentication.getAuthorities().iterator().next();
                assertThat(simpleGrantedAuthority.getAuthority(), is(AuthRole.ROLE_USER.name()));
                return true;
            }));
        }
    }

    @Test
    public void setAuthenticationToSecurityContext() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            authUtilsImpl.setAuthenticationToSecurityContext("user", "pwd");
            Mockito.verify(securityContext).setAuthentication(Mockito.argThat(authentication -> {
                assertThat(authentication.getCredentials(), is("pwd"));
                assertThat(authentication.getPrincipal(), is("user"));
                assertThat(authentication.getAuthorities().size(), is(1));
                SimpleGrantedAuthority simpleGrantedAuthority = (SimpleGrantedAuthority) authentication.getAuthorities().iterator().next();
                assertThat(simpleGrantedAuthority.getAuthority(), is(AuthRole.ROLE_ADMIN.name()));
                return true;
            }));
        }
    }

    @Test
    public void checkAdminRights_authIsNull() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            assertFalse(authUtilsImpl.checkAdminRights(AuthRole.ROLE_USER));
        }
    }

    @Test
    public void checkAdminRights_noAuthorities() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Authentication authentication = Mockito.mock(Authentication.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.when(authentication.getAuthorities()).thenReturn(null);
            assertFalse(authUtilsImpl.checkAdminRights(AuthRole.ROLE_USER));
        }
    }

    @Test
    public void checkAdminRights_found() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Authentication authentication = Mockito.mock(Authentication.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Collection<? extends GrantedAuthority> authorities = Arrays.asList(
                    new SimpleGrantedAuthority("NOTFOUND"),
                    new SimpleGrantedAuthority(AuthRole.ROLE_USER.name())
            );
            Mockito.<Collection<? extends GrantedAuthority>>when(authentication.getAuthorities())
                    .thenReturn(authorities);
            Mockito.when(authentication.getName()).thenReturn("authentication.getName()");
            assertTrue(authUtilsImpl.checkAdminRights(AuthRole.ROLE_USER));
        }
    }

    @Test
    public void checkAdminRights_notFound() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Authentication authentication = Mockito.mock(Authentication.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.<Collection<? extends GrantedAuthority>>when(authentication.getAuthorities())
                    .thenReturn(Collections.singletonList(new SimpleGrantedAuthority("NOTFOUND")));
            assertFalse(authUtilsImpl.checkAdminRights(AuthRole.ROLE_USER));
        }
    }

    @Test
    public void isAdminMultiAware_multiTenant() {
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).isSuperAdmin();
        assertTrue(spyAuthUtils.isAPAdmin());
    }

    @Test
    public void isAdminMultiAware_MonoTenant() {
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        Mockito.doReturn(true).when(spyAuthUtils).isAdmin();
        assertTrue(spyAuthUtils.isAPAdmin());
    }

    @Test
    public void runWithSecurityContext_AddSecurityContext() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        String expectedUsername = UUID.randomUUID().toString();
        String expectedPassword = UUID.randomUUID().toString();
        AuthenticatedProcedure expectedFunction = Mockito.mock(AuthenticatedProcedure.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.doNothing().when(spyAuthUtils).setAuthenticationToSecurityContext(Mockito.eq(expectedUsername), Mockito.eq(expectedPassword), Mockito.eq(AuthRole.ROLE_ADMIN));
        Mockito.doNothing().when(spyAuthUtils).clearSecurityContext();
        spyAuthUtils.runWithSecurityContext(expectedFunction, expectedUsername, expectedPassword, AuthRole.ROLE_ADMIN);
        Mockito.verify(spyAuthUtils).setAuthenticationToSecurityContext(expectedUsername, expectedPassword, AuthRole.ROLE_ADMIN);
        Mockito.verify(expectedFunction).invoke();
        Mockito.verify(spyAuthUtils).clearSecurityContext();
    }

    @Test
    public void runWithSecurityContext_NoSecurityContext() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        String expectedUsername = UUID.randomUUID().toString();
        String expectedPassword = UUID.randomUUID().toString();
        AuthenticatedProcedure expectedFunction = Mockito.mock(AuthenticatedProcedure.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED)).thenReturn(true);
        spyAuthUtils.runWithSecurityContext(expectedFunction, expectedUsername, expectedPassword, AuthRole.ROLE_ADMIN, false);
        Mockito.verify(spyAuthUtils, Mockito.never()).setAuthenticationToSecurityContext(Mockito.anyString(), Mockito.anyString(), Mockito.any());
        Mockito.verify(expectedFunction).invoke();
        Mockito.verify(spyAuthUtils, Mockito.never()).clearSecurityContext();
    }

    @Test
    public void runWithSecurityContext_NoSecurityContext_Force() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        String expectedUsername = UUID.randomUUID().toString();
        String expectedPassword = UUID.randomUUID().toString();
        AuthenticatedProcedure expectedFunction = Mockito.mock(AuthenticatedProcedure.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED)).thenReturn(true);
        Mockito.doNothing().when(spyAuthUtils).setAuthenticationToSecurityContext(Mockito.eq(expectedUsername), Mockito.eq(expectedPassword), Mockito.eq(AuthRole.ROLE_ADMIN));
        Mockito.doNothing().when(spyAuthUtils).clearSecurityContext();
        spyAuthUtils.runWithSecurityContext(expectedFunction, expectedUsername, expectedPassword, AuthRole.ROLE_ADMIN, true);
        Mockito.verify(spyAuthUtils).setAuthenticationToSecurityContext(expectedUsername, expectedPassword, AuthRole.ROLE_ADMIN);
        Mockito.verify(expectedFunction).invoke();
        Mockito.verify(spyAuthUtils).clearSecurityContext();
    }

    @Test
    public void runWithSecurityContext_ClearSecurityContextOnThrowException() {
        AuthUtilsImpl spyAuthUtils = Mockito.spy(authUtilsImpl);
        String username = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();
        AuthenticatedProcedure runnable = Mockito.mock(AuthenticatedProcedure.class);
        Mockito.doNothing().when(spyAuthUtils).setAuthenticationToSecurityContext(Mockito.eq(username), Mockito.eq(password), Mockito.eq(AuthRole.ROLE_ADMIN));
        Mockito.doNothing().when(spyAuthUtils).clearSecurityContext();
        Mockito.doThrow(new RuntimeException()).when(runnable).invoke();
        assertThrows(RuntimeException.class, () -> spyAuthUtils.runWithSecurityContext(runnable, username, password, AuthRole.ROLE_ADMIN, true));
        Mockito.verify(spyAuthUtils).setAuthenticationToSecurityContext(username, password, AuthRole.ROLE_ADMIN);
        Mockito.verify(runnable).invoke();
        Mockito.verify(spyAuthUtils).clearSecurityContext();
    }

    @Test
    public void clearSecurityContext() {
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::clearContext).thenCallRealMethod();
            authUtilsImpl.clearSecurityContext();
            mockedStatic.verify(SecurityContextHolder::clearContext);
        }
    }

    @Test
    public void testExecuteOnLoggedUser_PrincipalExists() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Authentication authentication = Mockito.mock(Authentication.class);
        Consumer<DomibusUserDetails> domibusUserDetailsConsumer = Mockito.mock(Consumer.class);
        Set<GrantedAuthority> authorities = new HashSet<>();
        DomibusUserDetailsImpl domibusUserDetails = new DomibusUserDetailsImpl("username", "password", authorities);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
            Mockito.when(authentication.getPrincipal()).thenReturn(domibusUserDetails);
            authUtilsImpl.executeOnLoggedUser(domibusUserDetailsConsumer);
            Mockito.verify(domibusUserDetailsConsumer).accept(domibusUserDetails);
        }
    }

    @Test
    public void testExecuteOnLoggedUser_PrincipalDoesntExists() {
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Consumer<DomibusUserDetails> domibusUserDetailsConsumer = Mockito.mock(Consumer.class);
        try (MockedStatic<SecurityContextHolder> mockedStatic = Mockito.mockStatic(SecurityContextHolder.class)) {
            mockedStatic.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            Mockito.when(securityContext.getAuthentication()).thenReturn(null);
            authUtilsImpl.executeOnLoggedUser(domibusUserDetailsConsumer);
            Mockito.verify(domibusUserDetailsConsumer, Mockito.never()).accept(Mockito.any());
        }
    }
}
