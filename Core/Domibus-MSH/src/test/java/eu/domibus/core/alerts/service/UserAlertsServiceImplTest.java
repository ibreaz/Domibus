package eu.domibus.core.alerts.service;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.core.alerts.configuration.account.AccountDisabledModuleConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfigurationBase;
import eu.domibus.core.alerts.configuration.generic.RepetitiveAlertConfiguration;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.EventProperties;
import eu.domibus.core.user.UserDaoBase;
import eu.domibus.core.user.UserLoginErrorReason;
import eu.domibus.core.user.UserPersistenceService;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class UserAlertsServiceImplTest {
    @Mock
    private UserDao userDao;
    @Mock
    DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private UserPersistenceService userPersistenceService;
    @Mock
    private DomainContextProvider domainContextProvider;
    @Mock
    private EventService eventService;
    @Mock
    protected UserDomainService userDomainService;
    @Mock
    protected DomainService domainService;
    @Mock
    private DomibusConfigurationService domibusConfigurationService;
    @Mock
    protected AlertConfigurationService alertConfigurationService;
    @InjectMocks
    private UserAlertsServiceImpl userAlertsService;

    @BeforeEach
    void setUp() {
        // No-op, fields are injected by Mockito
    }

    @Test
    public void testSendPasswordExpiredAlerts() {
        LocalDate today = LocalDate.of(2018, 10, 15);
        Integer maxPasswordAge = 10;
        Integer howManyDaysToGenerateAlertsAfterExpiration = 3;
        LocalDate from = LocalDate.of(2018, 10, 2);
        LocalDate to = LocalDate.of(2018, 10, 5);
        User user1 = new User();
        user1.setUserName("user1");
        user1.setPassword("anypassword");
        User user2 = new User();
        user2.setUserName("user2");
        user2.setPassword("anypassword");
        List<User> users = Arrays.asList(user1, user2);
        EventType eventType = EventType.PASSWORD_EXPIRED;
        @SuppressWarnings("unchecked")
        UserDaoBase<UserEntityBase> dao = mock(UserDaoBase.class);
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        try (MockedStatic<LocalDate> localDateMock = Mockito.mockStatic(LocalDate.class)) {
            localDateMock.when(LocalDate::now).thenReturn(today);
            when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
            when(alertConfiguration.isActive()).thenReturn(true);
            when(alertConfiguration.getDelay()).thenReturn(howManyDaysToGenerateAlertsAfterExpiration);
            when(userAlertsService.getMaximumPasswordAgeProperty()).thenReturn(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE);
            when(domibusPropertyProvider.getIntegerProperty(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE)).thenReturn(maxPasswordAge);
            when(userAlertsService.getUserDao()).thenReturn(dao);
//            when(dao.findWithPasswordChangedBetween(from, to, false)).thenReturn(users);
            when(userAlertsService.getEventTypeForPasswordExpired()).thenReturn(EventType.PASSWORD_EXPIRED);
            userAlertsService.triggerExpiredEvents(false, () -> false);
            InOrder inOrder = inOrder(eventService);
            inOrder.verify(eventService, times(2)).enqueuePasswordExpirationEvent(eq(EventType.PASSWORD_EXPIRED), any(User.class), eq(maxPasswordAge));
        }
    }

    @Test
    public void testSendPasswordImminentExpirationAlerts() {
        LocalDate today = LocalDate.of(2018, 10, 15);
        Integer maxPasswordAge = 10;
        Integer howManyDaysBeforeExpirationToGenerateAlerts = 4;
        LocalDate from = LocalDate.of(2018, 10, 5);
        LocalDate to = LocalDate.of(2018, 10, 9);
        UserEntityBase user1 = new User();
//        user1.setUserName("user1");
        user1.setPassword("anypassword");
        UserEntityBase user2 = new User();
//        user2.setUserName("user2");
        user2.setPassword("anypassword");
        List<UserEntityBase> users = Arrays.asList(user1, user2);
        EventType eventType = EventType.PASSWORD_IMMINENT_EXPIRATION;
        @SuppressWarnings("unchecked")
        UserDaoBase<UserEntityBase> dao = mock(UserDaoBase.class);
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        try (MockedStatic<LocalDate> localDateMock = Mockito.mockStatic(LocalDate.class)) {
            localDateMock.when(LocalDate::now).thenReturn(today);
            when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
            when(alertConfiguration.isActive()).thenReturn(true);
            when(alertConfiguration.getDelay()).thenReturn(howManyDaysBeforeExpirationToGenerateAlerts);
            when(userAlertsService.getMaximumPasswordAgeProperty()).thenReturn(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE);
            when(domibusPropertyProvider.getIntegerProperty(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE)).thenReturn(maxPasswordAge);
            when(userAlertsService.getEventTypeForPasswordImminentExpiration()).thenReturn(EventType.PASSWORD_IMMINENT_EXPIRATION);
            when(userAlertsService.getUserDao()).thenReturn(dao);
            when(dao.findWithPasswordChangedBetween(from, to, false)).thenReturn(users);
            userAlertsService.triggerImminentExpirationEvents(false, () -> false);
            InOrder inOrder = inOrder(eventService);
            inOrder.verify(eventService, times(2)).enqueuePasswordExpirationEvent(eq(EventType.PASSWORD_IMMINENT_EXPIRATION), any(UserEntityBase.class), eq(maxPasswordAge));
        }
    }

    @Test
    public void testSendPasswordImminentExpirationAlerts_inactive() {
        EventType eventType = EventType.PASSWORD_IMMINENT_EXPIRATION;
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        when(userAlertsService.getEventTypeForPasswordImminentExpiration()).thenReturn(EventType.PASSWORD_IMMINENT_EXPIRATION);
        when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
        when(alertConfiguration.isActive()).thenReturn(false);
        userAlertsService.triggerImminentExpirationEvents(false, () -> false);
        verifyNoInteractions(eventService);
    }

    @Test
    public void testSendPasswordAlerts() {
        doNothing().when(userAlertsService).triggerExpiredEvents(eq(true), any());
        doNothing().when(userAlertsService).triggerExpiredEvents(eq(false), any());
        doNothing().when(userAlertsService).triggerImminentExpirationEvents(eq(true), any());
        doNothing().when(userAlertsService).triggerImminentExpirationEvents(eq(false), any());
        userAlertsService.triggerPasswordExpirationEvents(() -> false);
        verify(userAlertsService).triggerExpiredEvents(eq(true), any());
        verify(userAlertsService).triggerExpiredEvents(eq(false), any());
        verify(userAlertsService).triggerImminentExpirationEvents(eq(true), any());
        verify(userAlertsService).triggerImminentExpirationEvents(eq(false), any());
    }

    @Test
    public void testSendPasswordAlerts_exception() {
        doThrow(new RuntimeException("Mock error")).when(userAlertsService).triggerExpiredEvents(eq(true), any());
        doThrow(new RuntimeException("Mock error")).when(userAlertsService).triggerImminentExpirationEvents(eq(true), any());
        userAlertsService.triggerPasswordExpirationEvents(() -> false);
        verify(userAlertsService).triggerExpiredEvents(eq(true), any());
        verify(userAlertsService).triggerImminentExpirationEvents(eq(true), any());
    }

    @Test
    public void doNotSendPasswordExpiredEventsIfPasswordExpirationIsDisabled() {
        EventType eventType = EventType.PASSWORD_EXPIRED;
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        when(userAlertsService.getEventTypeForPasswordExpired()).thenReturn(eventType);
        when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
        when(alertConfiguration.isActive()).thenReturn(true);
        when(userAlertsService.getMaximumPasswordAgeProperty()).thenReturn("propertyNameToCheck");
        when(domibusPropertyProvider.getIntegerProperty("propertyNameToCheck")).thenReturn(0);
        userAlertsService.triggerExpiredEvents(false, () -> false);
        verify(userAlertsService, never()).getUserDao();
    }

    @Test
    public void triggerDisabledEventTest() {
        User user1 = new User();
        user1.setUserName("user1");
        user1.setPassword("anypassword");
        when(userAlertsService.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        userAlertsService.triggerDisabledEvent(user1);
        verify(eventService, times(1)).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + user1.getUserName()), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_BAD_CREDENTIALS() {
        when(userAlertsService.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.BAD_CREDENTIALS);
        verify(eventService, times(1)).enqueueEvent(eq(EventType.USER_LOGIN_FAILURE), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_inactive() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        AlertModuleConfigurationBase loginFailureModuleConfiguration = mock(AlertModuleConfigurationBase.class);
        when(userAlertsService.getAccountDisabledConfiguration()).thenReturn(accountDisabledConfiguration);
        when(userAlertsService.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(true);
        userAlertsService.triggerLoginEvents(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1", UserLoginErrorReason.SUSPENDED);
        verify(eventService).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), anyString(), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_active_eachLogin() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        AlertModuleConfigurationBase loginFailureModuleConfiguration = mock(AlertModuleConfigurationBase.class);
        when(userAlertsService.getAccountDisabledConfiguration()).thenReturn(accountDisabledConfiguration);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(true);
        when(userAlertsService.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.SUSPENDED);
        verify(eventService).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_active_notEachLogin() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        AlertModuleConfigurationBase loginFailureModuleConfiguration = mock(AlertModuleConfigurationBase.class);
        when(userAlertsService.getAccountDisabledConfiguration()).thenReturn(accountDisabledConfiguration);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(false);
        when(userAlertsService.getUserType()).thenReturn(UserEntityBase.Type.CONSOLE);
        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.SUSPENDED);
        verify(eventService).enqueueEvent(eq(EventType.USER_LOGIN_FAILURE), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }
}
