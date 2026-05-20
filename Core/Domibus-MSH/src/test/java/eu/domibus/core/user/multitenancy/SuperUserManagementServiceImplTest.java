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
import eu.domibus.core.multitenancy.dao.UserDomainEntity;
import eu.domibus.core.user.UserPersistenceService;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserFilteringDao;
import eu.domibus.core.user.ui.UserManagementServiceImpl;
import eu.domibus.core.user.ui.UserRoleDao;
import eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class SuperUserManagementServiceImplTest {

    @InjectMocks
    @Mock
    private SuperUserManagementServiceImpl superUserManagementService;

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
    private UserManagementServiceImpl userManagementService;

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
    public void changePassword() {
        String username = "u1", currentPassword = "pass1", newPassword = "newPass1";

        superUserManagementService.changePassword(username, currentPassword, newPassword);
        verify(domainTaskExecutor).submit(any(Runnable.class));
    }

    @Test
    public void getPreferredDomainForUser(@Mock eu.domibus.api.user.User user,
            @Mock UserDomainEntity userDomainEntity1,
            @Mock UserDomainEntity userDomainEntity2) {

        when(user.getUserName()).thenReturn("user2");

        when(userDomainEntity1.getUserName()).thenReturn("user1");

        when(userDomainEntity2.getUserName()).thenReturn("user2");

        when(userDomainEntity2.getPreferredDomain()).thenReturn("domain2");

        when(userDomainDao.listPreferredDomains()).thenReturn(Arrays.asList(userDomainEntity1, userDomainEntity2));

        String res = superUserManagementService.getPreferredDomainForUser(user);

        assertEquals("domain2", res);
    }


}
