package eu.domibus.core.user;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.UserDomain;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.multitenancy.UserSessionsService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.user.UserManagementException;
import eu.domibus.api.user.UserState;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserRole;
import eu.domibus.core.user.ui.UserRoleDao;
import eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager;
import eu.domibus.core.user.ui.security.password.ConsoleUserPasswordHistoryDao;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart, Ion Perpegel
 * @since 4.0
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
public class UserPersistenceServiceImplTest {

    @Mock
    private UserDao userDao;
    @Mock
    private UserRoleDao userRoleDao;
    @Mock
    private ConsoleUserPasswordHistoryDao userPasswordHistoryDao;
    @Mock
    private BCryptPasswordEncoder bCryptEncoder;
    @Mock
    private UserDomainService userDomainService;
    @Mock
    private ConsoleUserSecurityPolicyManager securityPolicyManager;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private AlertConfigurationService alertConfigurationService;
    @Mock
    private EventService eventService;
    @Mock
    private UserSessionsService userSessionsService;
    @Mock
    private AuthCoreMapper authCoreMapper;
    @Mock
    private AuthUtils authUtils;
    @Mock
    private DomainContextProvider domainContextProvider;

    @InjectMocks
    private UserPersistenceServiceImpl userPersistenceService;

    @Test
    public void updateUsersTest() {
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName("addedUserName");
            setActive(true);
            setStatus(UserState.NEW.name());
        }};
        User addedUserEntity = new User() {{
            setPassword("password1");
        }};

        eu.domibus.api.user.User modifiedUser = new eu.domibus.api.user.User() {{
            setUserName("modifiedUserName");
            setActive(true);
            setStatus(UserState.UPDATED.name());
        }};

        eu.domibus.api.user.User deletedUser = new eu.domibus.api.user.User() {{
            setUserName("deletedUserName");
            setActive(true);
            setStatus(UserState.REMOVED.name());
        }};

        List<eu.domibus.api.user.User> users = Arrays.asList(addedUser, modifiedUser, deletedUser);

        when(authCoreMapper.userApiToUserSecurity(addedUser)).thenReturn(addedUserEntity);
        UserPersistenceServiceImpl spyService = spy(userPersistenceService);
        doNothing().when(spyService).updateUsers(anyCollection(), eq(false));
        doNothing().when(spyService).deleteUsers(any());

        spyService.updateUsers(users);

        verify(spyService, times(1)).updateUsers(anyCollection(), eq(false));
        verify(spyService, times(1)).deleteUsers(any());
    }

    @Test
    public void insertNewUsersTest() {
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName("addedUserName");
            setActive(true);
            setStatus(UserState.NEW.name());
        }};
        User addedUserEntity = new User() {{
            setPassword("password1");
        }};
        List<eu.domibus.api.user.User> addedUsers = Collections.singletonList(addedUser);

        when(authCoreMapper.userApiToUserSecurity(addedUser)).thenReturn(addedUserEntity);

        userPersistenceService.insertNewUsers(addedUsers);

        verify(userDao, times(1)).create(addedUserEntity);
        verify(userDomainService, times(1)).setDomainForUser(addedUser.getUserName(), addedUser.getDomain());
        verify(userDomainService, times(0)).setPreferredDomainForUser(addedUser.getUserName(), addedUser.getDomain());
    }

    @Test
    void insertNewUsersShouldFailIfUsernameAlreadyExists() {
        String testUsername = "testUsername";
        String testDomain = "testDomain";

        UserDomain existingUser = new UserDomain();
        existingUser.setUserName(testUsername);
        existingUser.setDomain(testDomain);

        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName(testUsername);
            setActive(true);
            setStatus(UserState.NEW.name());
        }};
        List<eu.domibus.api.user.User> addedUsers = Collections.singletonList(addedUser);

        doThrow(new UserManagementException("")).when(securityPolicyManager).validateUniqueUser(addedUser);

        assertThrows(UserManagementException.class, () -> userPersistenceService.insertNewUsers(addedUsers));
    }

    @Test
    public void insertNewUsersMultiTenantTest() {
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName("addedUserName");
            setActive(true);
            setStatus(UserState.NEW.name());
            setDomain("Domain2");
        }};
        User addedUserEntity = new User() {{
            setPassword("password1");
        }};
        List<eu.domibus.api.user.User> addedUsers = Collections.singletonList(addedUser);

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(mock(Domain.class));
        when(authCoreMapper.userApiToUserSecurity(addedUser)).thenReturn(addedUserEntity);

        userPersistenceService.insertNewUsers(addedUsers);

        verify(domainContextProvider, times(1)).setCurrentDomain(addedUser.getDomain());
        verify(userDao, times(1)).create(addedUserEntity);
        verify(userDomainService, times(1)).setDomainForUser(addedUser.getUserName(), addedUser.getDomain());
        verify(userDomainService, times(0)).setPreferredDomainForUser(addedUser.getUserName(), addedUser.getDomain());
    }

    @Test
    public void insertNewSuperUsersMultiTenantTest() {
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName("super1");
            setActive(true);
            setStatus(UserState.NEW.name());
            setDomain("default");
            setAuthorities(Collections.singletonList("ROLE_AP_ADMIN"));
        }};
        User addedUserEntity = new User() {{
            setPassword("password1");
        }};
        List<eu.domibus.api.user.User> addedUsers = Collections.singletonList(addedUser);

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(null);
        when(authCoreMapper.userApiToUserSecurity(addedUser)).thenReturn(addedUserEntity);
        UserPersistenceServiceImpl spyService = spy(userPersistenceService);
        doNothing().when(spyService).addRoleToUser(addedUser.getAuthorities(), addedUserEntity);

        spyService.insertNewUsers(addedUsers);

        verify(userDao, times(1)).create(addedUserEntity);
        verify(userDomainService, times(0)).setDomainForUser(addedUser.getUserName(), addedUser.getDomain());
        verify(userDomainService, times(1)).setPreferredDomainForUser(addedUser.getUserName(), addedUser.getDomain());
    }

    @Test
    public void deleteUsersMultiTenantTest() {
        eu.domibus.api.user.User deletedUser = new eu.domibus.api.user.User() {{
            setUserName("deletedUserName");
            setActive(true);
            setStatus(UserState.REMOVED.name());
            setDomain("domain2");
        }};
        List<eu.domibus.api.user.User> deletedUsers = Collections.singletonList(deletedUser);
        User deletedUserEntity = new User() {{
            setPassword("password1");
        }};

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(mock(Domain.class));
        when(userDao.loadUserByUsername(deletedUser.getUserName())).thenReturn(deletedUserEntity);

        userPersistenceService.deleteUsers(deletedUsers);

        verify(domainContextProvider, times(1)).setCurrentDomain(deletedUser.getDomain());
        verify(userDao, times(1)).delete(deletedUserEntity);
        verify(userSessionsService, times(1)).invalidateSessions(deletedUserEntity);
    }

    @Test
    public void updatedUsersMultiTenantTest() {
        eu.domibus.api.user.User modifiedUser = new eu.domibus.api.user.User() {{
            setUserName("modifiedUserName");
            setActive(true);
            setStatus(UserState.UPDATED.name());
            setDomain("domain2");
            setAuthorities(Collections.emptyList());
        }};
        List<eu.domibus.api.user.User> modifiedUsers = Collections.singletonList(modifiedUser);
        User updatedUserEntity = new User() {{
            setPassword("password1");
        }};

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(mock(Domain.class));
        when(userDao.loadUserByUsername(modifiedUser.getUserName())).thenReturn(updatedUserEntity);

        userPersistenceService.updateUsers(modifiedUsers, false);

        verify(domainContextProvider, times(1)).setCurrentDomain(modifiedUser.getDomain());
        verify(securityPolicyManager, times(1)).applyLockingPolicyOnUpdate(modifiedUser, updatedUserEntity);
        verify(userDao, times(1)).update(updatedUserEntity);
    }

    @Test
    public void internalUpdateUsersTest(@Mock UserRole mockUserRole) {
        final User userEntity = spy(new User() {{
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }});
        eu.domibus.api.user.User user = new eu.domibus.api.user.User() {{
            setActive(true);
            setAuthorities(Collections.singletonList(AuthRole.ROLE_AP_ADMIN.name()));
        }};
        Collection<eu.domibus.api.user.User> users = Collections.singletonList(user);

        when(userDao.loadUserByUsername(any())).thenReturn(userEntity);
        when(userRoleDao.findByName(anyString())).thenReturn(mockUserRole);
        UserPersistenceServiceImpl spyService = spy(userPersistenceService);
        doNothing().when(spyService).checkCanUpdateIfCurrentUser(user, userEntity);

        spyService.updateUsers(users, true);

        verify(securityPolicyManager, times(1)).applyLockingPolicyOnUpdate(user, userEntity);
        verify(securityPolicyManager, times(1)).changePassword(userEntity, user.getPassword());
        verify(userEntity, times(1)).setEmail(user.getEmail());
        verify(spyService, times(1)).addRoleToUser(user.getAuthorities(), userEntity);
        verify(userDao, times(1)).update(userEntity);
        verify(userDomainService, times(1)).setPreferredDomainForUser(user.getUserName(), user.getDomain());
    }

    @Test
    void changePasswordPasswordsNotMatchTest() {
        String userName = "user1";
        String currentPassword = "currentPassword";
        String newPassword = "newPassword";

        final User userEntity = new User() {{
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }};

        when(userDao.loadUserByUsername(anyString())).thenReturn(userEntity);

        assertThrows(UserManagementException.class, () -> userPersistenceService.changePassword(userName, currentPassword, newPassword));
    }

    @Test
    public void changePasswordTest() {
        String userName = "user1";
        String currentPassword = "currentPassword";
        String newPassword = "newPassword";

        final User userEntity = new User() {{
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }};

        when(userDao.loadUserByUsername(anyString())).thenReturn(userEntity);
        when(bCryptEncoder.matches(currentPassword, userEntity.getPassword())).thenReturn(true);

        userPersistenceService.changePassword(userName, currentPassword, newPassword);

        InOrder inOrder = inOrder(securityPolicyManager, userDao);
        inOrder.verify(securityPolicyManager, times(1)).changePassword(userEntity, newPassword);
        inOrder.verify(userDao, times(1)).update(userEntity);
    }

    @Test
    public void updateRolesIfNecessaryTest(@Mock UserRole mockUserRole) {
        final User existing = spy(new User() {{
            setUserName("user1");
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
            addRole(new UserRole(AuthRole.ROLE_ADMIN.name()));
        }});

        eu.domibus.api.user.User user = new eu.domibus.api.user.User() {{
            setUserName("user1");
            setActive(true);
            setAuthorities(Collections.singletonList(AuthRole.ROLE_USER.name()));
        }};

        doNothing().when(existing).clearRoles();
        when(userRoleDao.findByName(anyString())).thenReturn(mockUserRole);

        userPersistenceService.updateRolesIfNecessary(user, existing);

        verify(userSessionsService, times(1)).invalidateSessions(existing);
    }

    @Test
    public void filterModifiedUsersTest() {
        eu.domibus.api.user.User user1 = mock(eu.domibus.api.user.User.class);
        List<eu.domibus.api.user.User> users = new ArrayList<>();
        users.add(user1);

        UserPersistenceServiceImpl spyService = spy(userPersistenceService);
        doReturn(true).when(spyService).isUpdated(user1);
        doReturn(false).when(spyService).isPasswordChanged(user1);

        Collection<eu.domibus.api.user.User> result1 = spyService.filterModifiedUserWithoutPasswordChange(users);
        assertEquals(1, result1.size());

        doReturn(true).when(spyService).isPasswordChanged(user1);
        Collection<eu.domibus.api.user.User> result2 = spyService.filterModifiedUserWithoutPasswordChange(users);
        assertTrue(result2.isEmpty());

        doReturn(false).when(spyService).isUpdated(user1);
        Collection<eu.domibus.api.user.User> result3 = spyService.filterModifiedUserWithPasswordChange(users);
        assertTrue(result3.isEmpty());

        doReturn(true).when(spyService).isUpdated(user1);
        Collection<eu.domibus.api.user.User> result4 = spyService.filterModifiedUserWithPasswordChange(users);
        assertEquals(1, result4.size());
    }

    @Test
    public void isPasswordChangedTest_empty() {
        eu.domibus.api.user.User user1 = mock(eu.domibus.api.user.User.class);
        when(user1.getPassword()).thenReturn(StringUtils.EMPTY);
        boolean res1 = userPersistenceService.isPasswordChanged(user1);
        assertFalse(res1);
    }

    @Test
    public void isPasswordChangedTest_new() {
        eu.domibus.api.user.User user1 = mock(eu.domibus.api.user.User.class);
        when(user1.getPassword()).thenReturn("newPass");
        boolean res2 = userPersistenceService.isPasswordChanged(user1);
        assertTrue(res2);
    }

    @Test
    public void isPasswordChangedTest() {
        eu.domibus.api.user.User user1 = mock(eu.domibus.api.user.User.class);
        when(user1.getPassword()).thenReturn(null);
        boolean res3 = userPersistenceService.isPasswordChanged(user1);
        assertFalse(res3);
    }

    @Test
    public void isUpdatedTest() {
        eu.domibus.api.user.User user1 = mock(eu.domibus.api.user.User.class);
        when(user1.getStatus()).thenReturn(UserState.UPDATED.name(), UserState.REMOVED.name(), UserState.PERSISTED.name());
        boolean res1 = userPersistenceService.isUpdated(user1);
        assertTrue(res1);
        boolean res2 = userPersistenceService.isUpdated(user1);
        assertFalse(res2);
        boolean res3 = userPersistenceService.isUpdated(user1);
        assertFalse(res3);
    }

    @Test
    public void checkCanUpdateIfCurrentUser() {
        eu.domibus.api.user.User user = mock(eu.domibus.api.user.User.class);
        User existing = mock(User.class);
        DomibusUserDetailsImpl loggedUser = mock(DomibusUserDetailsImpl.class);
        String userName1 = "userName1", userName2 = "userName2";
        when(authUtils.getUserDetails()).thenReturn(loggedUser);
        when(loggedUser.getUsername()).thenReturn(userName1);
        when(user.getUserName()).thenReturn(userName2);

        userPersistenceService.checkCanUpdateIfCurrentUser(user, existing);

        verify(existing, times(0)).isActive();
    }

    @Test
    void checkCanUpdateIfCurrentUser_ChangeActive() {
        eu.domibus.api.user.User user = mock(eu.domibus.api.user.User.class);
        User existing = mock(User.class);
        DomibusUserDetailsImpl loggedUser = mock(DomibusUserDetailsImpl.class);
        String userName = "userName";
        when(authUtils.getUserDetails()).thenReturn(loggedUser);
        when(loggedUser.getUsername()).thenReturn(userName);
        when(user.getUserName()).thenReturn(userName);
        when(existing.isActive()).thenReturn(true);
        when(user.isActive()).thenReturn(false);

        assertThrows(UserManagementException.class, () -> userPersistenceService.checkCanUpdateIfCurrentUser(user, existing));
    }

    @Test
    void checkCanUpdateIfCurrentUser_ChangeRole() {
        eu.domibus.api.user.User user = mock(eu.domibus.api.user.User.class);
        User existing = mock(User.class);
        DomibusUserDetailsImpl loggedUser = mock(DomibusUserDetailsImpl.class);
        String userName = "userName";
        when(authUtils.getUserDetails()).thenReturn(loggedUser);
        when(loggedUser.getUsername()).thenReturn(userName);
        when(user.getUserName()).thenReturn(userName);
        when(existing.isActive()).thenReturn(true);
        when(user.isActive()).thenReturn(true);
        UserPersistenceServiceImpl spyService = spy(userPersistenceService);
        doReturn(false).when(spyService).sameRoles(user, existing);

        assertThrows(UserManagementException.class, () -> spyService.checkCanUpdateIfCurrentUser(user, existing));
        verify(existing, atLeastOnce()).isActive();
    }
}
