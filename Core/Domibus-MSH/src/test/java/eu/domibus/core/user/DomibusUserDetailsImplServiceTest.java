package eu.domibus.core.user;

import com.google.common.collect.Sets;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.core.security.UserDetailServiceImpl;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserRole;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusUserDetailsImplServiceTest {

    @Mock
    private UserDao userDao;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private UserService userManagementService;

    @Mock
    private DomainService domainService;

    @Mock
    private UserDomainService userDomainService;

    @Mock
    private BCryptPasswordEncoder bCryptPasswordEncoder;

    @InjectMocks
    private UserDetailServiceImpl userDetailService;

    @Test
    public void loadUserByUsernameSuccessfully() {
        User user = new User() {
            {
                setUserName("admin");
                setPassword("whateverdifferentthandefaultpasswordhash");
            }
        };
        when(userDao.loadActiveUserByUsername("admin")).thenReturn(user);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("true");
        when(userManagementService.getDaysTillExpiration("admin")).thenReturn(90);


        DomibusUserDetailsImpl admin = (DomibusUserDetailsImpl) userDetailService.loadUserByUsername("admin");

        assertEquals("whateverdifferentthandefaultpasswordhash", admin.getPassword());
        assertEquals("admin", admin.getUsername());
        assertFalse(admin.isDefaultPasswordUsed());
    }

    @Test
    public void loadUserByUsernameSuccessfullyUsingDefaultPassword() {
        User user = new User() {
            {
                setUserName("user");
                setPassword("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36");
            }
        };
        when(userDao.loadActiveUserByUsername("admin")).thenReturn(user);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("true");
        when(userManagementService.getDaysTillExpiration("admin")).thenReturn(90);

        DomibusUserDetailsImpl admin = (DomibusUserDetailsImpl) userDetailService.loadUserByUsername("admin");

        assertEquals("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36", admin.getPassword());
        assertEquals("user", admin.getUsername());
    }

    @Test
    public void loadUserByUsernameSuccessfullyUsingDefaultPasswordWarningDisabled() {
        User user = new User() {
            {
                setUserName("user");
                setPassword("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36");
            }
        };
        when(userDao.loadActiveUserByUsername("admin")).thenReturn(user);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("false");
        when(userManagementService.getDaysTillExpiration("admin")).thenReturn(90);

        DomibusUserDetailsImpl admin = (DomibusUserDetailsImpl) userDetailService.loadUserByUsername("admin");

        assertEquals("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36", admin.getPassword());
        assertEquals("user", admin.getUsername());
        assertFalse(admin.isDefaultPasswordUsed());
    }

    @Test
    public void loadUserByUsername_AllDomainsAvailableToSuperAdminUsers() {
        User superAdmin = new User() {
            {
                setUserName("super");
                setPassword("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36");
                addRole(new UserRole(AuthRole.ROLE_AP_ADMIN.name()));
            }
        };

        final List<Domain> domains = Arrays.asList(
                new Domain("red", "Ro"),
                new Domain("yellow", "Ma"),
                new Domain("blue", "Nia"));

        when(userDao.loadActiveUserByUsername("super")).thenReturn(superAdmin);

        when(domainService.getDomains()).thenReturn(domains);

        DomibusUserDetailsImpl admin = (DomibusUserDetailsImpl) userDetailService.loadUserByUsername("super");

        assertEquals(Sets.newHashSet("red", "yellow", "blue"), admin.getAvailableDomainCodes());
    }

    @Test
    public void loadUserByUsername_DomainsAvailableToNormalUsers() {
        User superAdmin = new User() {
            {
                setUserName("admin");
                setPassword("$2a$10$5uKS72xK2ArGDgb2CwjYnOzQcOmB7CPxK6fz2MGcDBM9vJ4rUql36");
                addRole(new UserRole(AuthRole.ROLE_USER.name()));
            }
        };
        when(userDao.loadActiveUserByUsername("admin")).thenReturn(superAdmin);
        when(userDomainService.getDomainForUser("admin")).thenReturn("red");

        DomibusUserDetailsImpl admin = (DomibusUserDetailsImpl) userDetailService.loadUserByUsername("admin");

        assertEquals(Collections.singleton("red"), admin.getAvailableDomainCodes());
    }

    @Test
    void testUserNotFound() {

        when(userDao.loadActiveUserByUsername("adminNotInThere")).thenReturn(null);

        Assertions.assertThrows(UsernameNotFoundException. class, () -> userDetailService.loadUserByUsername("adminNotInThere"));
    }

}
