package eu.domibus.web.security;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainTaskException;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.DomibusUserDetails;
import eu.domibus.core.user.UserService;
import eu.domibus.core.user.multitenancy.AllUsersManagementServiceImpl;
import eu.domibus.core.user.ui.UserManagementServiceImpl;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InjectMocks;
import org.mockito.Mockito;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AuthenticationServiceBaseTest {

    // AuthenticationServiceBase is abstract: a CALLS_REAL_METHODS mock gives the partial-mock
    // semantics these tests need, with the collaborators wired in by hand below.
    AuthenticationServiceBase authenticationServiceBase;

    @BeforeEach
    public void setUpAuthenticationService() {
        authenticationServiceBase = Mockito.mock(AuthenticationServiceBase.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(authenticationServiceBase, "domainService", domainService);
        ReflectionTestUtils.setField(authenticationServiceBase, "authUtils", authUtils);
    }

    @Mock
    DomainService domainService;

    @Mock
    @Qualifier(AllUsersManagementServiceImpl.BEAN_NAME)
    private UserService allUserManagementService;

    @Mock
    @Qualifier(UserManagementServiceImpl.BEAN_NAME)
    private UserService userManagementService;

    @Mock
    private AuthUtils authUtils;

    private List<Domain> domains = new ArrayList<>();

    @BeforeEach
    public void setUp() throws Exception {
        final Domain domain1 = new Domain("domain1", "domain 1");
        final Domain domain2 = new Domain("domain2", "domain 2");

        domains.add(domain1);
        domains.add(domain2);
    }

    @Test
    public void test_changeDomain_DomainDoesntExists() {
        final String domainCode = "domain3";
        when(domainService.getDomains()).thenReturn(domains);

        try {
            //tested method
            authenticationServiceBase.changeDomain(domainCode);
            Assertions.fail("Exception expected");
        } catch (Exception e) {
            Assertions.assertEquals(DomainTaskException.class, e.getClass());
        }
    }

    @Test
    public void test_changeDomain_DomainEmpty() {
        final String domainCode = StringUtils.EMPTY;

        try {
            //tested method
            authenticationServiceBase.changeDomain(domainCode);
            Assertions.fail("Exception expected");
        } catch (Exception e) {
            Assertions.assertEquals(DomainTaskException.class, e.getClass());
        }
    }

    @Test
    public void testChangePassword(@Mock DomibusUserDetailsImpl loggedUser) {
        String currentPass = "old", newPass = "new";
        // getUserService is abstract and returns null on a CALLS_REAL_METHODS mock
        doReturn(userManagementService).when(authenticationServiceBase).getUserService();
        doReturn(loggedUser).when(authenticationServiceBase).getLoggedUser();
        when(authUtils.isSuperAdmin()).thenReturn(false);

        authenticationServiceBase.changePassword(currentPass, newPass);
        verify(userManagementService).changePassword(loggedUser.getUsername(), currentPass, newPass);
        verify(allUserManagementService, never()).changePassword(loggedUser.getUsername(), currentPass, newPass);

    }
}
