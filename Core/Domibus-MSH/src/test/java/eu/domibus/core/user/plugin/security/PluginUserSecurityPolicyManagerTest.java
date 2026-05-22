package eu.domibus.core.user.plugin.security;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.multitenancy.UserSessionsService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.core.alerts.service.PluginUserAlertsServiceImpl;
import eu.domibus.core.user.plugin.AuthenticationDAO;
import eu.domibus.core.user.plugin.security.password.PluginUserPasswordHistoryDao;
import eu.domibus.core.user.ui.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static eu.domibus.core.user.plugin.security.PluginUserSecurityPolicyManager.LOGIN_SUSPENSION_TIME;
import static eu.domibus.core.user.plugin.security.PluginUserSecurityPolicyManager.MAXIMUM_LOGIN_ATTEMPT;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 4.1
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginUserSecurityPolicyManagerTest {

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    PluginUserPasswordHistoryDao userPasswordHistoryDao;

    @Mock
    AuthenticationDAO userDao;

    @Mock
    BCryptPasswordEncoder bcryptEncoder;

    @Mock
    PluginUserAlertsServiceImpl userAlertsService;

    @Mock
    UserDomainService userDomainService;

    @Mock
    DomainService domainService;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    UserSessionsService userSessionsService;

    @InjectMocks
    PluginUserSecurityPolicyManager userSecurityPolicyManager;

    @Test
    public void testGetPasswordComplexityPatternProperty() {
        String result = userSecurityPolicyManager.getPasswordComplexityPatternProperty();
        Assertions.assertEquals(PluginUserSecurityPolicyManager.PASSWORD_COMPLEXITY_PATTERN, result);
    }

    @Test
    public void testGetPasswordHistoryPolicyProperty() {
        String result = userSecurityPolicyManager.getPasswordHistoryPolicyProperty();
        Assertions.assertEquals(PluginUserSecurityPolicyManager.PASSWORD_HISTORY_POLICY, result);
    }

    @Test
    public void testGetMaximumDefaultPasswordAgeProperty() {
        String result = userSecurityPolicyManager.getMaximumDefaultPasswordAgeProperty();
        Assertions.assertEquals(PluginUserSecurityPolicyManager.MAXIMUM_DEFAULT_PASSWORD_AGE, result);
    }

    @Test
    public void testGetMaximumPasswordAgeProperty() {
        String result = userSecurityPolicyManager.getMaximumPasswordAgeProperty();
        Assertions.assertEquals(PluginUserSecurityPolicyManager.MAXIMUM_PASSWORD_AGE, result);
    }

    @Test
    public void testGetWarningDaysBeforeExpiration() {
        String result = userSecurityPolicyManager.getWarningDaysBeforeExpirationProperty();
        Assertions.assertEquals(null, result);
    }

    @Test
    public void testGetMaxAttemptAmount() {
        UserEntityBase user = new User();
        when(domibusPropertyProvider.getIntegerProperty(MAXIMUM_LOGIN_ATTEMPT)).thenReturn(5);

        int result = userSecurityPolicyManager.getMaxAttemptAmount(user);

        Assertions.assertEquals(5, result);
    }

    @Test
    public void testGetSuspensionInterval() {

        when(domibusPropertyProvider.getIntegerProperty(LOGIN_SUSPENSION_TIME)).thenReturn(3600);

        int result = userSecurityPolicyManager.getSuspensionInterval();

        Assertions.assertEquals(3600, result);
    }
}
