package eu.domibus.core.user.ui.security;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.multitenancy.UserSessionsService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.core.alerts.service.ConsoleUserAlertsServiceImpl;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserRole;
import eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager;
import eu.domibus.core.user.ui.security.password.ConsoleUserPasswordHistoryDao;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager.LOGIN_SUSPENSION_TIME;
import static eu.domibus.core.user.ui.security.ConsoleUserSecurityPolicyManager.MAXIMUM_LOGIN_ATTEMPT;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 4.1
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ConsoleUserSecurityPolicyManagerTest {

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    ConsoleUserPasswordHistoryDao userPasswordHistoryDao;

    @Mock
    UserDao userDao;

    @Mock
    BCryptPasswordEncoder bcryptEncoder;

    @Mock
    ConsoleUserAlertsServiceImpl userAlertsService;

    @Mock
    UserDomainService userDomainService;

    @Mock
    DomainService domainService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    UserSessionsService userSessionsService;

    @InjectMocks
    ConsoleUserSecurityPolicyManager userSecurityPolicyManager;

    @Test
    public void testGetPasswordComplexityPatternProperty() {
        String result = userSecurityPolicyManager.getPasswordComplexityPatternProperty();
        Assertions.assertEquals(ConsoleUserSecurityPolicyManager.PASSWORD_COMPLEXITY_PATTERN, result);
    }

    @Test
    public void testGetPasswordHistoryPolicyProperty() {
        String result = userSecurityPolicyManager.getPasswordHistoryPolicyProperty();
        Assertions.assertEquals(ConsoleUserSecurityPolicyManager.PASSWORD_HISTORY_POLICY, result);
    }

    @Test
    public void testGetMaximumDefaultPasswordAgeProperty() {
        String result = userSecurityPolicyManager.getMaximumDefaultPasswordAgeProperty();
        Assertions.assertEquals(ConsoleUserSecurityPolicyManager.MAXIMUM_DEFAULT_PASSWORD_AGE, result);
    }

    @Test
    public void testGetMaximumPasswordAgeProperty() {
        String result = userSecurityPolicyManager.getMaximumPasswordAgeProperty();
        Assertions.assertEquals(ConsoleUserSecurityPolicyManager.MAXIMUM_PASSWORD_AGE, result);
    }

    @Test
    public void testGetWarningDaysBeforeExpiration() {
        String result = userSecurityPolicyManager.getWarningDaysBeforeExpirationProperty();
        Assertions.assertEquals(ConsoleUserSecurityPolicyManager.WARNING_DAYS_BEFORE_EXPIRATION, result);
    }

    @Test
    public void getMaxAttemptAmountTest() {
        User user = new User();
        user.setUserName("user1");
        user.addRole(new UserRole(AuthRole.ROLE_AP_ADMIN.name()));
        when(domibusPropertyProvider.getIntegerProperty(MAXIMUM_LOGIN_ATTEMPT)).thenReturn(20);

        int result = userSecurityPolicyManager.getMaxAttemptAmount(user);

        Assertions.assertEquals(20, result);
    }

    @Test
    public void getCurrentOrDefaultDomainForUserTest() {

        when(domibusPropertyProvider.getIntegerProperty(LOGIN_SUSPENSION_TIME)).thenReturn(3600);

        int result = userSecurityPolicyManager.getSuspensionInterval();

        Assertions.assertEquals(3600, result);
    }
}
