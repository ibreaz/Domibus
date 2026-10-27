package eu.domibus.core.user.multitenancy;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.user.User;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.service.ConsoleUserAlertsServiceImpl;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.multitenancy.dao.UserDomainDao;
import eu.domibus.core.user.UserPersistenceService;
import eu.domibus.core.user.UserService;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserFilteringDao;
import eu.domibus.core.user.ui.UserManagementServiceImpl;
import eu.domibus.core.user.ui.UserRoleDao;
import eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AllUsersManagementServiceImplTest {

    private AllUsersManagementServiceImpl allUsersManagementService;

    @BeforeEach
    public void setUp() {
        allUsersManagementService = new AllUsersManagementServiceImpl(superUserManagementService, userManagementService, userDomainService);
    }

    @Mock
    @Qualifier(SuperUserManagementServiceImpl.BEAN_NAME)
    private UserService superUserManagementService;

    @Mock
    @Qualifier(UserManagementServiceImpl.BEAN_NAME)
    private UserService userManagementService;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Mock
    UserPersistenceService userPersistenceService;

    @Mock
    protected UserRoleDao userRoleDao;

    @Mock
    protected UserDao userDao;

    @Mock
    protected UserDomainService userDomainService;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    ConsoleUserSecurityPolicyManager userPasswordManager;

    @Mock
    ConsoleUserAlertsServiceImpl userAlertsService;

    @Mock
    UserDomainDao userDomainDao;

    @Mock
    protected AuthUtils authUtils;

    @Mock
    UserFilteringDao userFilteringDao;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomainService domainService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    AuthCoreMapper authCoreMapper;

    @Test
    public void findUsers() {
        List<User> users = new ArrayList<>();
        users.add(new User() {
            {
                setUserName("user1");
            }
        });
        List<User> superUsers = new ArrayList<>();
        superUsers.add(new User() {
            {
                setUserName("super1");
            }
        });
        when(userManagementService.findUsers()).thenReturn(users);
        when(superUserManagementService.findUsers()).thenReturn(superUsers);

        List<User> all = allUsersManagementService.findUsers();

        assertEquals(all.size(), 2);
        assertEquals(all.get(0).getUserName(), "user1");
        assertEquals(all.get(1).getUserName(), "super1");
    }

    @Test
    public void findUsersWithFilters(@Mock eu.domibus.api.user.User user,
            @Mock eu.domibus.api.user.User user1) {
        List<User> users = new ArrayList<>();
        users.add(user);
        List<User> superUsers = new ArrayList<>();
        superUsers.add(user1);
        when(userManagementService.findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10)).thenReturn(users);
        when(superUserManagementService.findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10)).thenReturn(superUsers);

        List<User> all = allUsersManagementService.findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10);

        assertEquals(all.size(), 2);
    }

    @Test
    public void updateUsers() {
        eu.domibus.api.user.User user = new User();
        eu.domibus.api.user.User superUser = new User();
        List<User> users = new ArrayList<>();
        users.add(user);
        List<User> superUsers = new ArrayList<>();
        superUsers.add(superUser);
        List<User> allUsers = Arrays.asList(user, superUser);
        user.setAuthorities(Arrays.asList(AuthRole.ROLE_ADMIN.name()));
        superUser.setAuthorities(Arrays.asList(AuthRole.ROLE_AP_ADMIN.name()));

        allUsersManagementService.updateUsers(allUsers);
        {
            List<User> regularUsers;
//            when(userManagementService.updateUsers(regularUsers = any())).thenReturn(regularUsers.get(0), user);
//
//            List<User> superUsers;
//
//            when(superUserManagementService.updateUsers(superUsers = any())).thenReturn(superUsers.get(0), superUser);
        }
    }

    @Test
    public void changePassword() {
        String username = "username";
        String currentPassword = "currentPassword";
        String newPassword = "newPassword";
        when(userDomainService.getDomainForUser(username)).thenReturn("domain");

        allUsersManagementService.changePassword(username, currentPassword, newPassword);
        verify(userManagementService).changePassword(username, currentPassword, newPassword);
        verify(superUserManagementService, never()).changePassword(username, currentPassword, newPassword);
    }
}
