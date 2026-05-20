package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthType;
import eu.domibus.api.user.UserState;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.api.user.plugin.PluginUserService;
import eu.domibus.core.converter.AuthCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.user.plugin.PluginUserMapper;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.PluginUserFilterRequestRO;
import eu.domibus.web.rest.ro.PluginUserRO;
import eu.domibus.web.rest.ro.PluginUserResultRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginUserResourceTest {

    @InjectMocks
    PluginUserResource userResource;

    @Mock
    PluginUserMapper pluginUserMapper;

    @Mock
    private PluginUserService pluginUserService;

    @Mock
    AuthCoreMapper authCoreMapper;

    @Mock
    private CsvServiceImpl csvServiceImpl;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    UserDomainService userDomainService;

    @Test
    public void findUsersTest() {
        AuthType authType = AuthType.BASIC;
        AuthRole authRole = AuthRole.ROLE_ADMIN;
        String originalUser = "originalUser1";
        String userName = "userName1";
        int pageStart = 1, pageSize = 10;

        AuthenticationEntity userAuthenticationEntity = new AuthenticationEntity();
        userAuthenticationEntity.setUserName(userName);
        List<AuthenticationEntity> userAuthenticationEntities = Arrays.asList(userAuthenticationEntity);

        PluginUserRO pluginUserRO = new PluginUserRO();
        pluginUserRO.setUserName(userName);
        List<PluginUserRO> pluginUserROList = Arrays.asList(pluginUserRO);
        when(pluginUserService.countUsers(authType, authRole, originalUser, userName)).thenReturn(1L);
        when(pluginUserService.findUsers(authType, authRole, originalUser, userName, pageStart, pageSize)).thenReturn(userAuthenticationEntities);
        when(pluginUserMapper.convertAndPrepareUsers(userAuthenticationEntities)).thenReturn(pluginUserROList);

        PluginUserFilterRequestRO req = new PluginUserFilterRequestRO() {
            {
                setAuthType(authType);
                setAuthRole(authRole);
                setOriginalUser(originalUser);
                setUserName(userName);
                setPageStart(pageStart);
                setPageSize(pageSize);
            }
        };
        PluginUserResultRO result = userResource.findUsers(req);

        Assertions.assertNotNull(result);
        Assertions.assertEquals(pluginUserRO, result.getEntries().get(0));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void updateUsersTest() {
        PluginUserRO userRO = new PluginUserRO();
        userRO.setUserName("user1");
        userRO.setStatus(UserState.NEW.name());
        List<PluginUserRO> userROs = Arrays.asList(userRO);

        AuthenticationEntity user = new AuthenticationEntity();
        user.setUserName("user1");
        final List<AuthenticationEntity> userList = Arrays.asList(user);
        when(authCoreMapper.pluginUserROListToAuthenticationEntityList(userROs)).thenReturn(userList);

        userResource.updateUsers(userROs);
        List<AuthenticationEntity> addedUsers, updatedUsers, removedUsers;
        verify(pluginUserService).updateUsers(addedUsers = any(), updatedUsers = any(), removedUsers = any());
        assertEquals(1, addedUsers.size());
        assertEquals(0, updatedUsers.size());
        assertEquals(0, removedUsers.size());
        assertEquals("user1", addedUsers.get(0).getUserName());
    }

    @Test
    public void getExcludedColumns() {
        List<String> excludedCert = userResource.getExcludedColumns(AuthType.CERTIFICATE);
        assertEquals(excludedCert.size(), 9);
        Set<String> set1 = new HashSet<>(Arrays.asList("userName", "expirationDate", "active", "suspended"));
        boolean containsAll = set1.isEmpty() || excludedCert.stream().map(Object::toString)
                .anyMatch(s -> set1.remove(s) && set1.isEmpty());
        assertTrue(containsAll);

        List<String> excludedBasic = userResource.getExcludedColumns(AuthType.BASIC);
        assertEquals(excludedBasic.size(), 6);
        Set<String> set2 = new HashSet<>(Arrays.asList("certificateId", "authenticationType", "entityId", "status", "password", "domain"));
        containsAll = set2.isEmpty() || excludedBasic.stream().map(Object::toString)
                .anyMatch(s -> set2.remove(s) && set2.isEmpty());
        assertTrue(containsAll);
    }

    @Test
    public void getCustomColumnNames() {
        Map<String, String> customCert = userResource.getCustomColumnNames(AuthType.CERTIFICATE);
        assertEquals(customCert.size(), 1);
        assertTrue(customCert.get("authRoles".toUpperCase()).equals("Role"));
        Map<String, String> customBasic = userResource.getCustomColumnNames(AuthType.BASIC);
        assertEquals(customBasic.size(), 2);
        assertTrue(customBasic.get("UserName".toUpperCase()).equals("User Name"));
    }
}
