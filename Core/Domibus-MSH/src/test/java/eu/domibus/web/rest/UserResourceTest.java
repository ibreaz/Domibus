package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.user.User;
import eu.domibus.api.user.UserRole;
import eu.domibus.api.user.UserState;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.user.UserService;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.UserFilterRequestRO;
import eu.domibus.web.rest.ro.UserResponseRO;
import eu.domibus.web.rest.ro.UserResultRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserResourceTest {

    @InjectMocks
    UserResource userResource;

    @Mock
    private UserService allUserManagementService;

    @Mock
    private UserService userManagementService;

    @Mock
    AuthCoreMapper authCoreMapper;

    @Mock
    private CsvServiceImpl csvServiceImpl;

    @Mock
    private AuthUtils authUtils;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomainService domainService;

    @Mock
    DomainContextProvider domainContextProvider;

    private List<UserResponseRO> getUserResponseList() {
        final List<UserResponseRO> userResponseROList = new ArrayList<>();
        UserResponseRO userResponseRO = getUserResponseRO();
        userResponseROList.add(userResponseRO);
        return userResponseROList;
    }

    private UserResponseRO getUserResponseRO() {
        UserResponseRO userResponseRO = new UserResponseRO();
        userResponseRO.setUserName("username");
        userResponseRO.setEmail("email");
        userResponseRO.setActive(true);
        userResponseRO.setDomain("default");
        userResponseRO.setAuthorities(Arrays.asList("ROLE_USER"));
        userResponseRO.updateRolesField();
        userResponseRO.setStatus("PERSISTED");
        return userResponseRO;
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testUsers(@Mock Domain domain) {
        // Given
        User user = new User();
        user.setUserName("userName");
        user.setEmail("email");
        user.setActive(true);
        user.setAuthorities(Arrays.asList("ROLE_USER"));
        user.setStatus(UserState.PERSISTED.name());

        final List<User> userList = new ArrayList<User>();
        userList.add(user);

        final List<UserResponseRO> userResponseROList = getUserResponseList();
        List<Domain> domainsList = new ArrayList<>();
        domainsList.add(domain);
        when(userManagementService.findUsers()).thenReturn(userList);
        when(domain.getCode()).thenReturn("default");
        when(domainService.getDomains()).thenReturn(domainsList);
        when(authCoreMapper.userListToUserResponseROList(userList)).thenReturn(userResponseROList);

        // When
        List<UserResponseRO> userResponseROS = userResource.getUsers();
        userResource.updateUsers(userResponseROS);

        // Then
        Assertions.assertNotNull(userResponseROS);
        UserResponseRO userResponseRO = getUserResponseRO();
        Assertions.assertEquals(userResponseRO, userResponseROS.get(0));
    }

    @Test
    public void testRegularAdminRoles() {
        List<UserRole> userRoles = Arrays.asList(new UserRole(AuthRole.ROLE_ADMIN.name()));
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(userManagementService.findUserRoles()).thenReturn(userRoles);

        // When
        List<String> roles = userResource.userRoles();

        // Then
        Assertions.assertNotNull(roles);
        Assertions.assertFalse(roles.contains(AuthRole.ROLE_AP_ADMIN.name()), "ROLE_AP_ADMIN must not be returned for regular admins");
    }

    @Test
    public void testSuperAdminRole() {
        List<UserRole> userRoles = Arrays.asList(new UserRole(AuthRole.ROLE_ADMIN.name()));
        when(authUtils.isSuperAdmin()).thenReturn(true);
        when(allUserManagementService.findUserRoles()).thenReturn(userRoles);

        // When
        List<String> roles = userResource.userRoles();

        // Then
        Assertions.assertNotNull(roles);
        Assertions.assertTrue(roles.contains(AuthRole.ROLE_AP_ADMIN.name()), "ROLE_AP_ADMIN must be returned for super admins");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetCsv(@Mock UserFilterRequestRO request,
            @Mock UserResultRO entries,
            @Mock UserResponseRO userResponseRO,
            @Mock ResponseEntity<String> responseEntity) {
        List<UserResponseRO> usersResponseROList = new ArrayList<>();
        usersResponseROList.add(userResponseRO);
        when(userResource.retrieveAndPackageUsers(request)).thenReturn(entries);
        when(csvServiceImpl.exportToCSV(eq(entries.getEntries()), eq(UserResponseRO.class), anyMap(), anyList())).thenReturn(anyString());

        final ResponseEntity<String> csv = userResource.getCsv(request);

        Assertions.assertEquals(HttpStatus.OK, csv.getStatusCode());
    }

    @Test
    public void retrieveAndPackageUsers(@Mock UserFilterRequestRO request,
            @Mock UserResultRO entries,
            @Mock UserResponseRO userResponseRO,
            @Mock User user) {
        List<User> users = new ArrayList<>();
        users.add(user);
        List<UserResponseRO> userResponseROS = new ArrayList<>();
        userResponseROS.add(userResponseRO);
        when(userManagementService.findUsersWithFilters(request.getAuthRole(), request.getUserName(), request.getDeleted(),
                request.getPageStart(), request.getPageSize())).thenReturn(users);
        when(userResource.prepareResponse(users)).thenReturn(userResponseROS);

        Assertions.assertNotNull(userResource.retrieveAndPackageUsers(request));
    }
}
