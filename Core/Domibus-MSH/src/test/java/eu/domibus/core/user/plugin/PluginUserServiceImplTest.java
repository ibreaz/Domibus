package eu.domibus.core.user.plugin;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthType;
import eu.domibus.api.user.UserManagementException;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.core.alerts.service.PluginUserAlertsServiceImpl;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.user.plugin.security.PluginUserSecurityPolicyManager;
import eu.domibus.core.user.plugin.security.password.PluginUserPasswordHistoryDao;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.*;
import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.0
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginUserServiceImplTest {

    @Spy
    @InjectMocks
    private PluginUserServiceImpl pluginUserService;

    @Mock
    @Qualifier("securityAuthenticationDAO")
    private AuthenticationDAO securityAuthenticationDAO;

    @Mock
    private BCryptPasswordEncoder bcryptEncoder;

    @Mock
    private UserDomainService userDomainService;

    @Mock
    private DomainContextProvider domainProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    PluginUserAlertsServiceImpl userAlertsService;

    @Mock
    private PluginUserSecurityPolicyManager userSecurityPolicyManager;

    @Mock
    PluginUserPasswordHistoryDao pluginUserPasswordHistoryDao;

    @Mock
    private AuthCoreMapper authCoreMapper;

    @Test
    void testUpdateUsersWithDuplicateName() {
        AuthenticationEntity user1 = new AuthenticationEntity();
        user1.setUserName("username1");
        AuthenticationEntity user2 = new AuthenticationEntity();
        user2.setUserName("username1");

        List<AuthenticationEntity> addedUsers = Arrays.asList(user1, user2);
        List<AuthenticationEntity> updatedUsers = new ArrayList<>();
        List<AuthenticationEntity> removedUsers = new ArrayList<>();

        Assertions.assertThrows(UserManagementException.class, () -> pluginUserService.updateUsers(addedUsers, updatedUsers, removedUsers));
    }

    @Test
    void testUpdateUsersWithDuplicateCertificateId() {
        AuthenticationEntity user1 = new AuthenticationEntity();
        user1.setCertificateId("aaa");
        AuthenticationEntity user2 = new AuthenticationEntity();
        user2.setCertificateId("aaa");

        List<AuthenticationEntity> addedUsers = Arrays.asList(user1, user2);
        List<AuthenticationEntity> updatedUsers = new ArrayList<>();
        List<AuthenticationEntity> removedUsers = new ArrayList<>();

        Assertions.assertThrows(UserManagementException.class, () -> pluginUserService.updateUsers(addedUsers, updatedUsers, removedUsers));
    }

    @Test()
    public void testUpdateUsers() {
        Domain currentDomain = new Domain("d1", "D1");

        AuthenticationEntity added_user = new AuthenticationEntity();
        added_user.setCertificateId("added_user");
        added_user.setAuthRoles("ROLE_ADMIN");
        List<AuthenticationEntity> addedUsers = Collections.singletonList(added_user);

        AuthenticationEntity updated_user = new AuthenticationEntity();
        updated_user.setCertificateId("updated_user");
        updated_user.setAuthRoles("ROLE_ADMIN");
        List<AuthenticationEntity> updatedUsers = Collections.singletonList(updated_user);

        AuthenticationEntity deleted_user = new AuthenticationEntity();
        updated_user.setCertificateId("deleted_user");
        updated_user.setAuthRoles("ROLE_ADMIN");
        List<AuthenticationEntity> removedUsers = Collections.singletonList(deleted_user);
        when(domainProvider.getCurrentDomain()).thenReturn(currentDomain);
        doNothing().when(pluginUserService).insertNewUser(added_user, currentDomain);
        doNothing().when(pluginUserService).updateUser(updated_user);
        doNothing().when(pluginUserService).deleteUser(deleted_user);

        pluginUserService.updateUsers(addedUsers, updatedUsers, removedUsers);
        verify(pluginUserService).insertNewUser(added_user, currentDomain);
        verify(pluginUserService).updateUser(updated_user);
        verify(pluginUserService).deleteUser(deleted_user);
    }

    @Test()
    public void createFilterMapTest() {
        AuthType authType = AuthType.BASIC;
        AuthRole authRole = AuthRole.ROLE_ADMIN;
        String originalUser = "originalUser1";
        String userName = "userName1";

        Map<String, Object> filters = pluginUserService.createFilterMap(authType, authRole, originalUser, userName);

        Assertions.assertEquals("BASIC", filters.get("authType"));
        Assertions.assertEquals("ROLE_ADMIN", filters.get("authRoles"));
        Assertions.assertEquals("originalUser1", filters.get("originalUser"));
    }

    @Test()
    public void triggerPasswordAlertsTest() {
        pluginUserService.triggerPasswordAlerts(() -> false);
        verify(userAlertsService).triggerPasswordExpirationEvents(any(BooleanSupplier.class));
    }

    @Test()
    public void reactivateSuspendedUsersTest() {
        pluginUserService.reactivateSuspendedUsers(() -> false);
        verify(userSecurityPolicyManager).reactivateSuspendedUsers(any(BooleanSupplier.class));
    }

    @Test
    public void testInsertNewUser(@Mock AuthenticationEntity added_user,
            @Mock Domain currentDomain) {

        final String userName = "user1";
        final String password = "Domibus-111";
        when(added_user.getUserName()).thenReturn(userName);
        when(added_user.getPassword()).thenReturn(password);
        when(bcryptEncoder.encode(password)).thenReturn("encodedPassword");

        pluginUserService.insertNewUser(added_user, currentDomain);

        verify(userSecurityPolicyManager).validateComplexity(userName, password);

        verify(securityAuthenticationDAO).create(added_user);

        verify(userDomainService).setDomainForUser(added_user.getUniqueIdentifier(), currentDomain.getCode());
    }

    @Test
    public void testInsertNewUserWhenInvalidPassword(@Mock AuthenticationEntity added_user,
            @Mock Domain currentDomain) {

        final String userName = "admin";
        final String password = "Domibus";
        final String domain = "default";
        final String id = "id";
        final String errorMessage = "The password of admin user does not meet the minimum complexity requirements";
        when(added_user.getUserName()).thenReturn(userName);
        when(added_user.getPassword()).thenReturn(password);
        doThrow(new DomibusCoreException(DomibusCoreErrorCode.DOM_001, errorMessage))
                .when(userSecurityPolicyManager).validateComplexity(userName, password);

        try {
            pluginUserService.insertNewUser(added_user, currentDomain);
            Assertions.fail();
        } catch (DomibusCoreException e) {
            Assertions.assertEquals(e.getError(), DomibusCoreErrorCode.DOM_001);
        }

        verify(userSecurityPolicyManager).validateComplexity(userName, password);

        verify(securityAuthenticationDAO, never()).create(added_user);

        verify(bcryptEncoder, never()).encode(password);

        verify(userDomainService, never()).setDomainForUser(id, domain);
    }

    @Test
    public void checkUsers_duplicateUserNames(@Mock AuthenticationEntity user,
            @Mock AuthenticationEntity nonDuplicate,
            @Mock AuthenticationEntity duplicate) {
        // GIVEN
        final String duplicateUserName = "duplicateUserName";
        when(user.getUserName()).thenReturn(duplicateUserName);
        when(duplicate.getUserName()).thenReturn(duplicateUserName);

        // WHEN
        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(Arrays.asList(user, duplicate), new ArrayList<>()));

        Assertions.assertEquals("[DOM_001]:Cannot add user duplicateUserName more than once.", userManagementException.getMessage());

    }

    @Test
    public void checkUsers_duplicateCertificateIds(@Mock AuthenticationEntity user,
            @Mock AuthenticationEntity nonDuplicate,
            @Mock AuthenticationEntity duplicate) {
        // GIVEN
        final String duplicateCertificateId = "duplicateCertificateId";
        when(user.getCertificateId()).thenReturn(duplicateCertificateId);
        when(duplicate.getCertificateId()).thenReturn(duplicateCertificateId);

        // WHEN
        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(Arrays.asList(user, duplicate), new ArrayList<>()));
        Assertions.assertEquals("[DOM_001]:Cannot add user with certificate duplicateCertificateId more than once.", userManagementException.getMessage());

    }

    @Test
    public void checkUsers_nonAdminPluginUsersAddedWithoutOriginalUser(@Mock AuthenticationEntity adminUser,
            @Mock AuthenticationEntity validUser,
            @Mock AuthenticationEntity nonValidUser) {

        when(adminUser.getAuthRoles()).thenReturn(AuthRole.ROLE_ADMIN.name());

        when(adminUser.getUserName()).thenReturn("adminUser");

        when(validUser.getUserName()).thenReturn("validUser");

        when(validUser.getAuthRoles()).thenReturn(AuthRole.ROLE_USER.name());

        when(validUser.getOriginalUser()).thenReturn("urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1");

        when(nonValidUser.getUserName()).thenReturn("nonValidUser");

        when(nonValidUser.getAuthRoles()).thenReturn(AuthRole.ROLE_USER.name());

        // WHEN
        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(Arrays.asList(adminUser, validUser, nonValidUser), new ArrayList<>()));

        Assertions.assertEquals("[DOM_001]:Cannot add or update the user nonValidUser having the ROLE_USER role without providing the original user value.", userManagementException.getMessage());

    }

    @Test
    public void checkUsers_nonAdminPluginUsersUpdatedWithoutOriginalUser(@Mock AuthenticationEntity adminUser,
            @Mock AuthenticationEntity validUser,
            @Mock AuthenticationEntity nonValidUser) {

        when(adminUser.getAuthRoles()).thenReturn(AuthRole.ROLE_ADMIN.name());

        when(validUser.getAuthRoles()).thenReturn(AuthRole.ROLE_USER.name());

        when(validUser.getOriginalUser()).thenReturn("urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1");

        when(nonValidUser.getUserName()).thenReturn("nonValidUser");

        when(nonValidUser.getAuthRoles()).thenReturn(AuthRole.ROLE_USER.name());

        // WHEN
        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(new ArrayList<>(), Arrays.asList(adminUser, validUser, nonValidUser)));

        Assertions.assertEquals("[DOM_001]:Cannot add or update the user nonValidUser having the ROLE_USER role without providing the original user value.", userManagementException.getMessage());

    }

    @Test
    public void checkUsers_InvalidUserName_SplChar(@Mock AuthenticationEntity addedUser) {

        when(addedUser.getUserName()).thenReturn("AdminUser!1234");

        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(Collections.singletonList(addedUser), new ArrayList<>()));

        Assertions.assertEquals("[DOM_001]:Plugin User username contains unsupported characters. Allowed characters are: letters (a-z, A-Z), digits (0-9), and the symbols '.', '@', '_' and '-'.", userManagementException.getMessage());

    }

    @Test
    public void checkUsers_InvalidUserName_length(@Mock AuthenticationEntity addedUser) {

        when(addedUser.getUserName()).thenReturn("Ad1");

        UserManagementException userManagementException = Assertions.assertThrows(UserManagementException.class,
                () -> pluginUserService.checkUsers(Collections.singletonList(addedUser), new ArrayList<>()));
        Assertions.assertEquals("[DOM_001]:Plugin User username should be between 4 and 255 characters long.", userManagementException.getMessage());
    }

    @Test
    public void checkUsers_InvalidOriginalUserPattern(@Mock AuthenticationEntity addedUser) {
        String testOriginalUser = "urn:oasis:names:tc:ebcore:partyid-type:test1";
        when(addedUser.getUserName()).thenReturn("User_1234");
        when(addedUser.getAuthRoles()).thenReturn(AuthRole.ROLE_USER.name());
        when(addedUser.getOriginalUser()).thenReturn(testOriginalUser);

        pluginUserService.checkUsers(Collections.singletonList(addedUser), new ArrayList<>());
    }


}