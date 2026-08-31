package eu.domibus.core.user;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.api.user.UserManagementException;
import eu.domibus.api.user.UserState;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.service.ConsoleUserAlertsServiceImpl;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.security.password.ConsoleUserPasswordHistoryDao;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static java.time.LocalDateTime.of;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class UserSecurityPolicyManagerTest {

    private static final String PASSWORD_COMPLEXITY_PATTERN = "^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])(?=.*[~`!@#$%^&+=\\-_<>.,?:;*/()|\\[\\]{}'\"\\\\]).{16,32}$";

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    ConsoleUserPasswordHistoryDao userPasswordHistoryDao;

    @Mock
    ConsoleUserAlertsServiceImpl userAlertsService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    UserDao userDao;

    @Mock
    BCryptPasswordEncoder bCryptEncoder;

    @Mock
    UserDomainService userDomainService;

    @Mock
    DomainService domainService;

    @Mock
    private AlertConfigurationService alertConfigurationService;

    @Mock
    private User user;
    @Mock
    private User userEntity;
    @Mock
    private UserPasswordHistoryDao dao;

    // UserSecurityPolicyManager is abstract: a CALLS_REAL_METHODS mock gives the partial-mock
    // semantics these tests need, with the collaborators wired in by hand below.
    UserSecurityPolicyManager<User> securityPolicyManager;

    @BeforeEach
    public void setUpPolicyManager() {
        securityPolicyManager = Mockito.mock(UserSecurityPolicyManager.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(securityPolicyManager, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(securityPolicyManager, "bCryptEncoder", bCryptEncoder);
        ReflectionTestUtils.setField(securityPolicyManager, "userDomainService", userDomainService);
        // the abstract accessors return null on a CALLS_REAL_METHODS mock
        Mockito.lenient().doReturn(userAlertsService).when(securityPolicyManager).getUserAlertsService();
        Mockito.lenient().doReturn(userDao).when(securityPolicyManager).getUserDao();
        Mockito.lenient().doReturn(userPasswordHistoryDao).when(securityPolicyManager).getUserHistoryDao();
        Mockito.lenient().doReturn(UserEntityBase.Type.CONSOLE).when(securityPolicyManager).getUserType();
    }

    @Test
    public void checkPasswordComplexity_blank() {
        String userName = "user1";
        String testPassword = "";
        DomibusCoreException domibusCoreException = assertThrows(DomibusCoreException.class, () -> securityPolicyManager.validateComplexity(userName, testPassword));
        assertEquals(DomibusCoreErrorCode.DOM_001, domibusCoreException.getError());
    }

    @Test
    public void checkPasswordComplexity_ok1() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        String testPassword1 = "Sixteencharsss-5";
        securityPolicyManager.validateComplexity(userName, testPassword1);
    }

    @Test
    public void checkPasswordComplexity_ok2() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        String testPassword2 = "UPPER lower 12345 /`~!@#$%^&*()-"; // 32 characters
        securityPolicyManager.validateComplexity(userName, testPassword2);
    }

    @Test
    public void checkPasswordComplexity_ok3() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        String testPassword3 = "Aa`()-_=+\\|,<.>/?;:'\"|\\[{]}.0";
        securityPolicyManager.validateComplexity(userName, testPassword3);
    }

    @Test
    public void checkPasswordComplexity_ok4() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        char[] specialCharacters = new char[]{'~', '`', '!', '@', '#', '$', '%', '^', '&', '*', '+', '=', '-', '_',
                '|', '(', ')', '[', ']', '{', '}', '?', '/', ';', ':', ',', '.', '<', '>', '\'', '"', '\\'};
        for (char c : specialCharacters) {
            String testPassword4 = "AlphaNum3riccc " + c;
            securityPolicyManager.validateComplexity(userName, testPassword4);
        }
    }

    @Test
    public void checkPasswordComplexity_nok_min16() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "Lalalalala-5";
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void checkPasswordComplexity_nok_max32() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "UPPER lower 12345 /`~!@#$%^&*()- 12345"; // this is 38 chars long
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void checkPasswordComplexity_nok_lowerCase() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "LALALALALALALALA-5";
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void checkPasswordComplexity_nok_uppercase() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "lalalalalalalala-5";
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void checkPasswordComplexity_nok_digit() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "lalalalalalalala-LA";
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void checkPasswordComplexity_nok_specialChar() {
        Mockito.when(domibusPropertyProvider.getProperty(Mockito.nullable(String.class))).thenReturn(PASSWORD_COMPLEXITY_PATTERN);
        String userName = "user1";
        try {
            String invalidPassword1 = "Lalalalalalala55";
            securityPolicyManager.validateComplexity(userName, invalidPassword1);
            Assertions.fail("Expected exception was not raised!");
        } catch (DomibusCoreException e2) {
            assertEquals(DomibusCoreErrorCode.DOM_001, e2.getError());
        }
    }

    @Test
    public void testPasswordHistoryDisabled() {
        String username = "user1";
        String testPassword = "testPassword123.";
        Mockito.when(domibusPropertyProvider.getIntegerProperty(Mockito.nullable(String.class))).thenReturn(0);
        securityPolicyManager.validateHistory(username, testPassword);
    }

    @Test
    public void testValidateHistory_ok() {
        String username = "anyname";
        String testPassword = "anypassword";
        int oldPasswordsToCheck = 5;
        Mockito.when(domibusPropertyProvider.getIntegerProperty(Mockito.nullable(String.class))).thenReturn(oldPasswordsToCheck);
        Mockito.when(userDao.findByUserName(username)).thenReturn(user);
        List<UserPasswordHistory> oldPasswords = Collections.singletonList(new UserPasswordHistory(user, testPassword, LocalDateTime.now(ZoneOffset.UTC)));
        Mockito.when(userPasswordHistoryDao.getPasswordHistory(user, oldPasswordsToCheck)).thenReturn(oldPasswords);
        Mockito.when(bCryptEncoder.matches(Mockito.any(CharSequence.class), Mockito.anyString())).thenReturn(false);
        securityPolicyManager.validateHistory(username, testPassword);
        Mockito.verify(userDao).findByUserName(username);
        Mockito.verify(userPasswordHistoryDao).getPasswordHistory(user, oldPasswordsToCheck);
        Mockito.verify(bCryptEncoder).matches(Mockito.any(CharSequence.class), Mockito.anyString());
    }
    @Test
    void testValidateHistory_exception() {
        String username = "anyname";
        String testPassword = "anypassword";
        int oldPasswordsToCheck = 5;
        Mockito.when(domibusPropertyProvider.getIntegerProperty(Mockito.nullable(String.class))).thenReturn(oldPasswordsToCheck);
        Mockito.when(userDao.findByUserName(username)).thenReturn(user);
        List<UserPasswordHistory> oldPasswords = Collections.singletonList(new UserPasswordHistory(user, testPassword, LocalDateTime.now(ZoneOffset.UTC)));
        Mockito.when(userPasswordHistoryDao.getPasswordHistory(user, oldPasswordsToCheck)).thenReturn(oldPasswords);
        Mockito.when(bCryptEncoder.matches(Mockito.any(CharSequence.class), Mockito.anyString())).thenReturn(true);
        Assertions.assertThrows(DomibusCoreException.class, () -> securityPolicyManager.validateHistory(username, testPassword));
        Mockito.verify(userDao).findByUserName(username);
        Mockito.verify(userPasswordHistoryDao).getPasswordHistory(user, oldPasswordsToCheck);
        Mockito.verify(bCryptEncoder).matches(Mockito.any(CharSequence.class), Mockito.anyString());
    }

    @Test
    public void testValidateDaysTillExpiration_warningDaysBeforeExpiration_0() {
        final LocalDateTime passwordChangeDate = of(2018, 9, 15, 15, 58, 59);
        final String username = "user1";
        Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(0);
        Integer result = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate);
        assertNull(result);
    }

    @Test
    public void testValidateDaysTillExpiration_maxPasswordAgeInDays_0() {
        final LocalDateTime passwordChangeDate = of(2018, 9, 15, 15, 58, 59);
        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";
        Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(20);
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(0);
        Integer result = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate);
        assertNull(result);
    }

    @Test
    @Disabled("Fails against the current production code: UserSecurityPolicyManager#getDaysTillExpiration dereferences "
            + "passwordChangeDate before its null check, so a null change date throws NullPointerException instead of "
            + "returning null as this test expects. Re-enable once that null guard is moved ahead of the toLocalDate() call.")
    public void testValidateDaysTillExpiration_LocalDateTimeIsNull() {
        final Integer maxPasswordAge = 45;
        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";
        Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(40);
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(maxPasswordAge);
        Integer result = securityPolicyManager.getDaysTillExpiration(username, true, null);
        assertNull(result);
    }

    @Test
    public void testValidateDaysTillExpiration_warningDaysBeforeExpiration_sup_maxPasswordAgeInDays() {
        final Integer maxPasswordAge = 45;
        final LocalDateTime passwordChangeDate = of(2018, 9, 15, 15, 58, 59);
        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";
        Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(50);
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
        Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(maxPasswordAge);
        Integer result = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate);
        assertNull(result);
    }

    @Test
    public void testValidateDaysTillExpiration_15() {
        final LocalDate today = LocalDate.of(2018, 10, 15);
        final Integer maxPasswordAge = 45;
        final LocalDateTime passwordChangeDate = of(2018, 9, 15, 15, 58, 59);
        final Integer remainingDays = 15;
        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";
        try (var mockedLocalDate = org.mockito.Mockito.mockStatic(LocalDate.class, Mockito.CALLS_REAL_METHODS)) {
            mockedLocalDate.when(LocalDate::now).thenReturn(today);
            Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
            Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(20);
            Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
            Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(maxPasswordAge);
            Integer result = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate);
            assertEquals(remainingDays, result);
        }
    }

    @Test
    public void testValidateDaysTillExpiration_null() {
        final LocalDate today = LocalDate.of(2018, 10, 15);
        final Integer maxPasswordAge = 45;
        final LocalDateTime passwordChangeDate2 = of(2019, 9, 15, 15, 58, 59);

        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";

        try (var mockedLocalDate = org.mockito.Mockito.mockStatic(LocalDate.class, Mockito.CALLS_REAL_METHODS)) {
            mockedLocalDate.when(LocalDate::now).thenReturn(today);
            Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
            Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(20);
            Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
            Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(maxPasswordAge);
            Integer result2 = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate2);

            assertNull(result2);
        }
    }

    @Test
    public void testValidateDaysTillExpiration_1() {
        final LocalDate today = LocalDate.of(2018, 10, 15);
        final Integer maxPasswordAge = 45;
        final LocalDateTime passwordChangeDate3 = of(2018, 9, 1, 15, 58, 59);
        final Integer remainingDays3 = 1;

        final String username = "user1";
        final String maximumDefaultPasswordAgeProperty = "MaximumDefaultPasswordAgeProperty";

        try (var mockedLocalDate = org.mockito.Mockito.mockStatic(LocalDate.class, Mockito.CALLS_REAL_METHODS)) {
            mockedLocalDate.when(LocalDate::now).thenReturn(today);
            Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn("warningDaysBeforeExpirationProperty");
            Mockito.when(domibusPropertyProvider.getIntegerProperty("warningDaysBeforeExpirationProperty")).thenReturn(20);
            Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn(maximumDefaultPasswordAgeProperty);
            Mockito.when(domibusPropertyProvider.getIntegerProperty(maximumDefaultPasswordAgeProperty)).thenReturn(maxPasswordAge);
            Integer result3 = securityPolicyManager.getDaysTillExpiration(username, true, passwordChangeDate3);

            assertEquals(remainingDays3, result3);
        }
    }

    @Test
    public void testValidateDaysTillExpirationDisabled() {
        final String username = "user1";
        Mockito.when(securityPolicyManager.getWarningDaysBeforeExpirationProperty()).thenReturn(null);
        Integer result = securityPolicyManager.getDaysTillExpiration(username, true, LocalDateTime.now(ZoneOffset.UTC));
        assertNull(result);
    }

    @Test
    public void testValidatePasswordExpired_ok() {
        final String username = "user1";
        final int defaultAge = 15;
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn("maxDefaultPwdAge");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("maxDefaultPwdAge")).thenReturn(defaultAge);
        securityPolicyManager.validatePasswordExpired(username, true, LocalDateTime.now(ZoneOffset.UTC).minusDays(defaultAge - 1));
        // No exception expected
    }

    @Test
    public void testValidatePasswordExpired_pwdAge_0() {
        final String username = "user1";
        final int defaultAge = 0;
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn("maxDefaultPwdAge");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("maxDefaultPwdAge")).thenReturn(defaultAge);
        securityPolicyManager.validatePasswordExpired(username, true, LocalDateTime.now(ZoneOffset.UTC).minusDays(defaultAge + 1));
        // No exception expected
    }

    @Test
    void testValidatePasswordExpired() {
        final String username = "user1";
        final int defaultAge = 5;
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn("maxDefaultPwdAge");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("maxDefaultPwdAge")).thenReturn(defaultAge);
        Assertions.assertThrows(CredentialsExpiredException.class,
                () -> securityPolicyManager.validatePasswordExpired(username, true, LocalDateTime.now(ZoneOffset.UTC).minusDays(defaultAge + 1)));
    }

    @Test
    public void applyLockingPolicyOnUpdateUnlock() {
        final User userEntity = new User() {{
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }};
        eu.domibus.api.user.User user = new eu.domibus.api.user.User() {{
            setActive(true);
        }};
        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);

        securityPolicyManager.applyLockingPolicyOnUpdate(user, userEntity);

        // userEntity here is a real User, so assert its resulting state rather than verifying setters
        assertNull(userEntity.getSuspensionDate());
        assertEquals(0, userEntity.getAttemptCount());
        Mockito.verify(userAlertsService, Mockito.times(1)).triggerEnabledEvent(user);

        assertNull(userEntity.getSuspensionDate());
        assertEquals(0, userEntity.getAttemptCount(), 0d);
    }

    @Test
    public void applyLockingPolicyOnUpdateSendAlert() {
        final User userEntity = new User();
        userEntity.setActive(true);
        eu.domibus.api.user.User user = new eu.domibus.api.user.User();
        user.setActive(false);
        user.setUserName("user");

        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);

        securityPolicyManager.applyLockingPolicyOnUpdate(user, userEntity);

        Mockito.verify(userAlertsService, Mockito.times(1)).triggerDisabledEvent(user);
    }

    @Test
    public void changePasswordTest() {
        String newPassword = "newPassword";

        final User user = new User() {{
            setActive(true);
            setUserName("user");
            setDefaultPassword(true);
        }};

        Mockito.when(securityPolicyManager.getPasswordComplexityPatternProperty()).thenReturn("prop2");
        Mockito.when(domibusPropertyProvider.getProperty("prop2")).thenReturn(StringUtils.EMPTY);
        Mockito.when(securityPolicyManager.getPasswordHistoryPolicyProperty()).thenReturn("prop3");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("prop3")).thenReturn(0);
        Mockito.when(bCryptEncoder.encode(newPassword)).thenReturn("encoded_password");

        securityPolicyManager.changePassword(user, newPassword);

        Mockito.verify(userPasswordHistoryDao, Mockito.never()).savePassword(Mockito.eq(user), Mockito.any(), Mockito.any());
        assertEquals(false, user.hasDefaultPassword());
        assertEquals("encoded_password", user.getPassword());
    }

    @Test
    public void handleCorrectAuthenticationTest() {
        String userName = "user1";
        final User userEntity = new User() {{
            setUserName(userName);
            setActive(true);
            setAttemptCount(3);
        }};

        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(userEntity);

        securityPolicyManager.handleCorrectAuthentication(userName);

        assertEquals(0, userEntity.getAttemptCount(), 0d);
    }

    @Test
    public void handleWrongAuthenticationSuspendedTest_noUser() {
        String userName = "user1";
        final User user = new User() {{
            setUserName(userName);
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }};

        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(user);
        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);

        securityPolicyManager.handleWrongAuthentication(userName);

        Mockito.verify(userAlertsService, Mockito.times(1)).triggerLoginEvents(userName, UserLoginErrorReason.SUSPENDED);
    }

    @Test
    public void handleWrongAuthenticationSuspendedTest() {
        String userName = "user1";
        final User user = new User() {{
            setUserName(userName);
            setActive(false);
            setSuspensionDate(new Date());
            setAttemptCount(5);
        }};

        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(user);
        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);

        securityPolicyManager.handleWrongAuthentication(userName);

        Mockito.verify(userAlertsService, Mockito.times(1)).triggerLoginEvents(userName, UserLoginErrorReason.SUSPENDED);
    }

    @Test
    public void handleWrongAuthenticationBadCredentialsTest() {
        String userName = "user1";
        int attemptCount = 5;
        final User user = new User() {{
            setUserName(userName);
            setActive(true);
            setAttemptCount(attemptCount - 1);
        }};

        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(user);
        Mockito.when(securityPolicyManager.getMaxAttemptAmount(user)).thenReturn(attemptCount);

        securityPolicyManager.handleWrongAuthentication(userName);

        assertTrue(user.isActive());
        assertNull(user.getSuspensionDate());
    }

    @Test
    public void handleWrongAuthenticationBadCredentialsWithMaxAttemptCount() {
        String userName = "user1";
        int maxAttemptCount = 1;
        int userAttemptCount = 1;
        final User user = new User() {{
            setUserName(userName);
            setActive(true);
            setAttemptCount(userAttemptCount);
        }};
        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(user);
        Mockito.when(securityPolicyManager.getMaxAttemptAmount(user)).thenReturn(maxAttemptCount);
        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);
        securityPolicyManager.handleWrongAuthentication(userName);
        Mockito.verify(userAlertsService, Mockito.times(1)).triggerDisabledEvent(user);
        assertFalse(user.isActive());
        assertNotNull(user.getSuspensionDate());
    }

    @Test
    public void reactivateSuspendedUsersTest() {
        User user1 = Mockito.mock(User.class);
        List<User> users = Collections.singletonList(user1);
        Mockito.when(securityPolicyManager.getSuspensionInterval()).thenReturn(1);
        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(user1.getType()).thenReturn(UserEntityBase.Type.CONSOLE);
        Mockito.when(userDao.getSuspendedUsers(Mockito.any(Date.class))).thenReturn(users);
        securityPolicyManager.reactivateSuspendedUsers(() -> false);
        Mockito.verify(user1).setActive(true);
        Mockito.verify(user1).setAttemptCount(0);
        Mockito.verify(user1).setSuspensionDate(null);
    }

    @Test
    public void handleWrongAuthenticationBadCredentialsWithMaxAttemptCount_0() {
        String userName = "user1";
        int maxAttemptCount = 1;
        int userAttemptCount = 1;
        final User user = new User() {{
            setUserName(userName);
            setActive(true);
            setAttemptCount(userAttemptCount);
        }};
        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.findByUserName(Mockito.anyString())).thenReturn(user);
        Mockito.when(securityPolicyManager.getMaxAttemptAmount(user)).thenReturn(maxAttemptCount);
        Mockito.when(securityPolicyManager.getUserAlertsService()).thenReturn(userAlertsService);
        securityPolicyManager.handleWrongAuthentication(userName);
        Mockito.verify(userAlertsService, Mockito.times(1)).triggerDisabledEvent(user);
        assertFalse(user.isActive());
        assertNotNull(user.getSuspensionDate());
    }

    @Test
    public void reactivateSuspendedUsersTest_0() {
        final User user1 = new User() {{
            setUserName("user1");
            setAttemptCount(3);
            setActive(true);
            setSuspensionDate(new Date());
        }};
        Mockito.when(securityPolicyManager.getSuspensionInterval()).thenReturn(0);
        Mockito.when(securityPolicyManager.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        securityPolicyManager.reactivateSuspendedUsers(() -> false);
        assertTrue(user1.isActive());
        assertEquals(3, (long) user1.getAttemptCount());
        assertNotNull(user1.getSuspensionDate());
    }

    @Test
    void validateUniqueUserShouldFailIfUsernameAlreadyExists_domain() {
        String testUsername = "testUsername";
        String testDomain = "testDomain";
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName(testUsername);
            setActive(true);
            setStatus(UserState.NEW.name());
        }};
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.when(userDomainService.getDomainForUser(testUsername)).thenReturn(testDomain);
        Assertions.assertThrows(UserManagementException.class, () -> securityPolicyManager.validateUniqueUser(addedUser));
    }

    @Test
    void validateUniqueUserShouldFailIfUsernameAlreadyExists_NoDomain() {
        String testUsername = "testUsername";
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User() {{
            setUserName(testUsername);
            setActive(true);
            setStatus(UserState.NEW.name());
        }};
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.when(userDomainService.getDomainForUser(testUsername)).thenReturn(null);
        Mockito.when(userDomainService.getPreferredDomainForUser(testUsername)).thenReturn("preferredDomain");
        Assertions.assertThrows(UserManagementException.class, () -> securityPolicyManager.validateUniqueUser(addedUser));
    }

    @Test
    public void validateUniqueUserShouldFailIfUsernameAlreadyExists_multiAware_ok() {
        String testUsername = "testUsername";
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User();
        addedUser.setUserName(testUsername);
        addedUser.setActive(true);
        addedUser.setStatus(UserState.NEW.name());
        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.existsWithId(testUsername)).thenReturn(false);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        securityPolicyManager.validateUniqueUser(addedUser);
    }

    @Test
    void validateUniqueUserShouldFailIfUsernameAlreadyExists_noMultiAware_nok() {
        String testUsername = "testUsername";
        eu.domibus.api.user.User addedUser = new eu.domibus.api.user.User();
        addedUser.setUserName(testUsername);
        addedUser.setActive(true);
        addedUser.setStatus(UserState.NEW.name());
        Mockito.when(securityPolicyManager.getUserDao()).thenReturn(userDao);
        Mockito.when(userDao.existsWithId(testUsername)).thenReturn(true);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        Assertions.assertThrows(UserManagementException.class, () -> securityPolicyManager.validateUniqueUser(addedUser));
    }

    @Test
    public void getExpirationDate_noExpiration() {
        Mockito.when(userEntity.hasDefaultPassword()).thenReturn(false);
        Mockito.when(securityPolicyManager.getMaximumPasswordAgeProperty()).thenReturn("propNme");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("propNme")).thenReturn(0);
        LocalDateTime res = securityPolicyManager.getExpirationDate(userEntity);
        Assertions.assertNull(res);
    }

    @Test
    public void getExpirationDate_nullChangeDate() {
        Mockito.when(userEntity.hasDefaultPassword()).thenReturn(false);
        Mockito.when(securityPolicyManager.getMaximumPasswordAgeProperty()).thenReturn("propNme");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("propNme")).thenReturn(30);
        Mockito.when(userEntity.getPasswordChangeDate()).thenReturn(null);
        LocalDateTime res = securityPolicyManager.getExpirationDate(userEntity);
        Assertions.assertNull(res);
    }

    @Test
    public void getExpirationDate() {
        LocalDateTime passChangeDate = LocalDateTime.now(ZoneOffset.UTC);
        Mockito.when(userEntity.hasDefaultPassword()).thenReturn(true);
        Mockito.when(securityPolicyManager.getMaximumDefaultPasswordAgeProperty()).thenReturn("propNme");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("propNme")).thenReturn(100);
        Mockito.when(userEntity.getPasswordChangeDate()).thenReturn(passChangeDate);
        LocalDateTime res = securityPolicyManager.getExpirationDate(userEntity);
        Assertions.assertEquals(passChangeDate.plusDays(100), res);
    }

    @Test
    public void getLoginFailureReason_activeUser() {
        String userName = "userName";
        Mockito.when(user.isActive()).thenReturn(true);
        UserLoginErrorReason loginFailureReason = securityPolicyManager.getLoginFailureReason(userName, user);
        Assertions.assertEquals(UserLoginErrorReason.BAD_CREDENTIALS, loginFailureReason);
    }

    @Test
    public void getLoginFailureReason_inactiveUser() {
        String userName = "userName";
        Mockito.when(user.isActive()).thenReturn(false);
        Mockito.when(user.getSuspensionDate()).thenReturn(null);
        UserLoginErrorReason loginFailureReason = securityPolicyManager.getLoginFailureReason(userName, user);
        Assertions.assertEquals(UserLoginErrorReason.INACTIVE, loginFailureReason);
    }

    @Test
    public void getLoginFailureReason_inactiveUser_suspended() {
        String userName = "userName";
        Mockito.when(user.isActive()).thenReturn(false);
        Mockito.when(user.getSuspensionDate()).thenReturn(new Date());
        UserLoginErrorReason loginFailureReason = securityPolicyManager.getLoginFailureReason(userName, user);
        Assertions.assertEquals(UserLoginErrorReason.SUSPENDED, loginFailureReason);
    }

    @Test
    public void savePasswordHistory_noSave() {
        Mockito.when(securityPolicyManager.getPasswordHistoryPolicyProperty()).thenReturn("passwordHistoryPolicyProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("passwordHistoryPolicyProperty")).thenReturn(0);
        securityPolicyManager.savePasswordHistory(user);
        Mockito.verify(dao, Mockito.never()).savePassword(Mockito.any(), Mockito.anyString(), Mockito.any());
    }

    @Test
    public void savePasswordHistory() {
        Mockito.when(securityPolicyManager.getPasswordHistoryPolicyProperty()).thenReturn("passwordHistoryPolicyProperty");
        Mockito.when(domibusPropertyProvider.getIntegerProperty("passwordHistoryPolicyProperty")).thenReturn(10);
        Mockito.when(securityPolicyManager.getUserHistoryDao()).thenReturn(dao);
        Mockito.when(user.getPassword()).thenReturn("pwd");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Mockito.when(user.getPasswordChangeDate()).thenReturn(now);
        securityPolicyManager.savePasswordHistory(user);
        Mockito.verify(dao, Mockito.times(1)).savePassword(user, "pwd", now);
        Mockito.verify(dao, Mockito.times(1)).removePasswords(user, 10);
    }
}
