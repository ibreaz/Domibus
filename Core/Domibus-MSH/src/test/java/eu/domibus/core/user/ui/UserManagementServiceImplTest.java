package eu.domibus.core.user.ui;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedFunction;
import eu.domibus.api.user.UserManagementException;
import eu.domibus.core.alerts.service.ConsoleUserAlertsServiceImpl;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.user.UserPersistenceService;
import eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class UserManagementServiceImplTest {

    @InjectMocks
    private UserManagementServiceImpl userManagementService;

    @Mock
    ConsoleUserSecurityPolicyManager userPasswordManager;

    @Mock
    protected UserDao userDao;

    @Mock
    UserRoleDao userRoleDao;

    @Mock
    UserPersistenceService userPersistenceService;

    @Mock
    UserDomainService userDomainService;

    @Mock
    ConsoleUserAlertsServiceImpl consoleUserAlertsService;

    @Mock
    protected AuthUtils authUtils;

    @Mock
    UserFilteringDao userFilteringDao;

    @Mock
    DomainService domainService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    AuthCoreMapper authCoreMapper;

    @BeforeEach
    public void setUp() {
        // No-op, handled by MockitoExtension
    }

    @Test
    public void findUsersTest() {
        User userEntity = new User();
        userEntity.setPassword("user1");
        List<User> userEntities = Collections.singletonList(userEntity);
        eu.domibus.api.user.User user = new eu.domibus.api.user.User();
        user.setUserName("user1");
        List<eu.domibus.api.user.User> users = Collections.singletonList(user);
        String domainCode = "default";

        when(userDao.listUsers()).thenReturn(userEntities);
        when(authCoreMapper.userSecurityToUserApi(userEntity)).thenReturn(user);
        when(userDomainService.getDomainForUser(user.getUserName())).thenReturn(domainCode);

        List<eu.domibus.api.user.User> result = userManagementService.findUsers();

        Assertions.assertEquals(users, result);
        Assertions.assertEquals(domainCode, result.get(0).getDomain());
    }

    @Test
    public void findUserRoles() {
        UserRole userEntity = new UserRole("userRole1");
        List<UserRole> userEntities = Collections.singletonList(userEntity);

        when(userRoleDao.listRoles()).thenReturn(userEntities);

        List<eu.domibus.api.user.UserRole> result = userManagementService.findUserRoles();

        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals("userRole1", result.get(0).getRole());
    }

    @Test
    public void handleAuthenticationPolicyNoAttemptUpgrade() {
        String userName = "user1";
        userManagementService.handleWrongAuthentication(userName);
        verify(authUtils, times(1)).runFunctionWithDomibusSecurityContext(any(AuthenticatedFunction.class), eq(AuthRole.ROLE_ADMIN), eq(true));
    }

    @Test
    public void undoUserSuspension() {
        userManagementService.reactivateSuspendedUsers(() -> false);
        verify(userPasswordManager, times(1)).reactivateSuspendedUsers(any(BooleanSupplier.class));
    }

    @Test
    public void handleCorrectAuthenticationWithSomeFaileAttempts() {
        String userName = "user1";
        userManagementService.handleCorrectAuthentication(userName);
        verify(userPasswordManager, times(1)).handleCorrectAuthentication(userName);
    }

    @Test
    public void handleCorrectAuthenticationTest() {
        String userName = "user1";
        userManagementService.handleCorrectAuthentication(userName);
        verify(userPasswordManager, times(1)).handleCorrectAuthentication(userName);
    }

    @Test
    void getUserWithName_null() {
        when(userDao.findByUserName("username")).thenReturn(null);
        Assertions.assertThrows(UserManagementException.class, () -> userManagementService.getUserWithName("username"));
    }

    @Test
    void getUserWithName_ok() {
        when(userDao.findByUserName("username")).thenReturn(null);
        Assertions.assertThrows(UserManagementException.class, () -> userManagementService.getUserWithName("username"));
    }

    @Test
    public void validateExpiredPasswordTest() {
        final LocalDateTime passwordChangeDate = LocalDateTime.of(2018, 9, 15, 15, 58, 59);
        final String username = "user1";
        final User user = new User();
        user.setUserName(username);
        user.setPasswordChangeDate(passwordChangeDate);
        user.setDefaultPassword(true);

        when(userDao.findByUserName(username)).thenReturn(user);

        userManagementService.validateExpiredPassword(username);

        verify(userPasswordManager, times(1)).validatePasswordExpired(username, true, passwordChangeDate);
    }

    @Test
    public void testValidateDaysTillExpiration() {
        final LocalDateTime passwordChangeDate = LocalDateTime.of(2018, 9, 15, 15, 58, 59);
        final String username = "user1";
        final User user = new User();
        user.setUserName(username);
        user.setPasswordChangeDate(passwordChangeDate);
        user.setDefaultPassword(true);

        when(userDao.findByUserName(username)).thenReturn(user);
        when(userPasswordManager.getDaysTillExpiration(username, true, passwordChangeDate)).thenReturn(0);

        Integer result = userManagementService.getDaysTillExpiration(username);

        Assertions.assertEquals(0, result.longValue());
        verify(userPasswordManager, times(1)).getDaysTillExpiration(username, true, passwordChangeDate);
    }

    @Test
    public void validateAtLeastOneOfRoleTest_nok() {
        User deletedUser = new User();
        deletedUser.setDeleted(true);
        deletedUser.setActive(true);
        User inactiveUser = new User();
        inactiveUser.setDeleted(true);
        inactiveUser.setActive(true);
        List<User> users = Arrays.asList(deletedUser, inactiveUser);
        when(userDao.findByRole(AuthRole.ROLE_ADMIN)).thenReturn(users);
        try {
            userManagementService.ensureAtLeastOneActiveAdmin();
            Assertions.fail();
        } catch (UserManagementException ex) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, ex.getError());
        }
    }

    @Test
    public void validateAtLeastOneOfRoleTest_ok() {
        User validUser = new User();
        validUser.setDeleted(false);
        validUser.setActive(true);
        User deletedUser = new User();
        deletedUser.setDeleted(true);
        deletedUser.setActive(true);
        User inactiveUser = new User();
        inactiveUser.setDeleted(true);
        inactiveUser.setActive(true);
        List<User> users = Arrays.asList(validUser, deletedUser, inactiveUser);
        when(userDao.findByRole(AuthRole.ROLE_ADMIN)).thenReturn(users);
        userManagementService.ensureAtLeastOneActiveAdmin();
        // No exception expected
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void prepareUsers() {
        User userEntity = new User();
        userEntity.setPassword("user1");
        List<User> userEntities = Collections.singletonList(userEntity);
        eu.domibus.api.user.User user = new eu.domibus.api.user.User();
        user.setUserName("user1");
        List<eu.domibus.api.user.User> users = Collections.singletonList(user);
        @SuppressWarnings("unchecked")
        Function<eu.domibus.api.user.User, String> getDomainForUserFn = mock(Function.class);
        when(userManagementService.convertAndPrepareUser(getDomainForUserFn, userEntity)).thenReturn(user);
        List<eu.domibus.api.user.User> result = userManagementService.prepareUsers(getDomainForUserFn, userEntities);
        Assertions.assertEquals(users, result);
    }

    @Test
    public void convertAndPrepareUser() {
        User userEntity = new User();
        userEntity.setPassword("user1");
        eu.domibus.api.user.User user = new eu.domibus.api.user.User();
        user.setUserName("user1");
        String domainCode = "default";
        LocalDateTime expDate = LocalDateTime.now().plusDays(30);
        @SuppressWarnings("unchecked")
        Function<eu.domibus.api.user.User, String> getDomainForUserFn = mock(Function.class);
        when(authCoreMapper.userSecurityToUserApi(userEntity)).thenReturn(user);
        when(getDomainForUserFn.apply(user)).thenReturn(domainCode);
        when(userPasswordManager.getExpirationDate(userEntity)).thenReturn(expDate);
        eu.domibus.api.user.User result = userManagementService.convertAndPrepareUser(getDomainForUserFn, userEntity);
        Assertions.assertEquals(user, result);
        Assertions.assertEquals(domainCode, result.getDomain());
        Assertions.assertEquals(expDate, result.getExpirationDate());
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void updateUsers() {
        ArrayList<eu.domibus.api.user.User> users = new ArrayList<>();
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        doNothing().when(userManagementService).ensureAtLeastOneActiveAdmin();
        doNothing().when(userPersistenceService).updateUsers(users);
        userManagementService.updateUsers(users);
        verify(userPersistenceService, times(1)).updateUsers(users);
    }

    @Test
    public void updateUsers_multitenant() {
        ArrayList<eu.domibus.api.user.User> users = new ArrayList<>();
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        doNothing().when(userPersistenceService).updateUsers(users);
        userManagementService.updateUsers(users);
        verify(userPersistenceService, times(1)).updateUsers(users);
    }

    @Test
    public void triggerPasswordAlerts() {
        userManagementService.triggerPasswordAlerts(() -> false);
        verify(consoleUserAlertsService, times(1)).triggerPasswordExpirationEvents(any(BooleanSupplier.class));
    }

    @Test
    public void changePassword() {
        String username = "username";
        String currentPassword = "currentPassword";
        String newPassword = "newPassword";
        userManagementService.changePassword(username, currentPassword, newPassword);
        verify(userPersistenceService, times(1)).changePassword(username, currentPassword, newPassword);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void findUsersWithFiltersTest() {
        User userEntity = mock(User.class);
        eu.domibus.api.user.User user = mock(eu.domibus.api.user.User.class);
        @SuppressWarnings("unchecked")
        Function<eu.domibus.api.user.User, String> getDomainForUserFn = mock(Function.class);
        List<User> userEntities = Collections.singletonList(userEntity);
        List<eu.domibus.api.user.User> users = Collections.singletonList(user);
        Map<String, Object> filters = new HashMap<>();
        when(userManagementService.createFilterMap("admin", "true", AuthRole.ROLE_ADMIN)).thenReturn(filters);
        when(userFilteringDao.findPaged(1 * 10, 10, "entityId", true, filters)).thenReturn(userEntities);
        when(userManagementService.prepareUsers(getDomainForUserFn, userEntities)).thenReturn(users);
        List<eu.domibus.api.user.User> result = userManagementService.findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10, getDomainForUserFn);
        Assertions.assertEquals(users, result);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void findUsersWithFilters() {
        @SuppressWarnings("unchecked")
        Function<eu.domibus.api.user.User, String> getDomainForUserFn = mock(Function.class);
        doNothing().when(userManagementService).findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10, getDomainForUserFn);
        userManagementService.findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10);
        verify(userManagementService, times(1)).findUsersWithFilters(AuthRole.ROLE_ADMIN, "admin", "true", 1, 10, getDomainForUserFn);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void countUsers() {
        Map<String, Object> filters = new HashMap<>();
        when(userManagementService.createFilterMap("admin", "true", AuthRole.ROLE_ADMIN)).thenReturn(filters);
        userManagementService.countUsers(AuthRole.ROLE_ADMIN, "admin", "true");
        verify(userFilteringDao, times(1)).countEntries(filters);
    }

    @Test
    public void createFilterMap() {
        Map<String, Object> filters = userManagementService.createFilterMap("admin", "true", AuthRole.ROLE_ADMIN);
        Assertions.assertEquals(3, filters.size());
    }

    @Test
    public void createDefaultUserIfApplicable_EuLogin() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED)).thenReturn(true);
        userManagementService.createDefaultUserIfApplicable();
        // No exception expected
    }
}
