package eu.domibus.core.alerts.service;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.core.alerts.configuration.account.AccountDisabledModuleConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.generic.RepetitiveAlertConfiguration;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.EventProperties;
import eu.domibus.core.user.UserLoginErrorReason;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests the real {@link ConsoleUserAlertsServiceImpl} (instead of trying to {@code @InjectMocks}
 * the abstract {@link UserAlertsServiceImpl}, which Mockito cannot instantiate) and spies on it
 * only where the original test stubbed out one of its own methods.
 */
@ExtendWith(MockitoExtension.class)
public class UserAlertsServiceImplTest {

    @Mock
    private UserDao userDao;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private EventService eventService;
    @Mock
    private AlertConfigurationService alertConfigurationService;

    private ConsoleUserAlertsServiceImpl userAlertsService;

    @BeforeEach
    void setUp() {
        userAlertsService = Mockito.spy(new ConsoleUserAlertsServiceImpl(userDao, alertConfigurationService));
        ReflectionTestUtils.setField(userAlertsService, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(userAlertsService, "eventService", eventService);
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
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        try (MockedStatic<LocalDate> localDateMock = Mockito.mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            localDateMock.when(LocalDate::now).thenReturn(today);
            when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
            when(alertConfiguration.isActive()).thenReturn(true);
            when(alertConfiguration.getDelay()).thenReturn(howManyDaysToGenerateAlertsAfterExpiration);
            when(domibusPropertyProvider.getIntegerProperty(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE)).thenReturn(maxPasswordAge);
            when(userDao.findWithPasswordChangedBetween(from, to, false)).thenReturn(users);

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
        User user1 = new User();
        user1.setUserName("user1");
        user1.setPassword("anypassword");
        User user2 = new User();
        user2.setUserName("user2");
        user2.setPassword("anypassword");
        List<User> users = Arrays.asList(user1, user2);
        EventType eventType = EventType.PASSWORD_IMMINENT_EXPIRATION;
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
        try (MockedStatic<LocalDate> localDateMock = Mockito.mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            localDateMock.when(LocalDate::now).thenReturn(today);
            when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
            when(alertConfiguration.isActive()).thenReturn(true);
            when(alertConfiguration.getDelay()).thenReturn(howManyDaysBeforeExpirationToGenerateAlerts);
            when(domibusPropertyProvider.getIntegerProperty(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE)).thenReturn(maxPasswordAge);
            when(userDao.findWithPasswordChangedBetween(from, to, false)).thenReturn(users);

            userAlertsService.triggerImminentExpirationEvents(false, () -> false);

            InOrder inOrder = inOrder(eventService);
            inOrder.verify(eventService, times(2)).enqueuePasswordExpirationEvent(eq(EventType.PASSWORD_IMMINENT_EXPIRATION), any(UserEntityBase.class), eq(maxPasswordAge));
        }
    }

    @Test
    public void testSendPasswordImminentExpirationAlerts_inactive() {
        EventType eventType = EventType.PASSWORD_IMMINENT_EXPIRATION;
        RepetitiveAlertConfiguration alertConfiguration = mock(RepetitiveAlertConfiguration.class);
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
        when(alertConfigurationService.getConfiguration(eventType.geDefaultAlertType())).thenReturn(alertConfiguration);
        when(alertConfiguration.isActive()).thenReturn(true);
        when(domibusPropertyProvider.getIntegerProperty(ConsoleUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE)).thenReturn(0);

        userAlertsService.triggerExpiredEvents(false, () -> false);

        verifyNoInteractions(userDao);
    }

    @Test
    public void triggerDisabledEventTest() {
        User user1 = new User();
        user1.setUserName("user1");
        user1.setPassword("anypassword");

        userAlertsService.triggerDisabledEvent(user1);

        verify(eventService, times(1)).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + user1.getUserName()), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_BAD_CREDENTIALS() {
        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.BAD_CREDENTIALS);

        verify(eventService, times(1)).enqueueEvent(eq(EventType.USER_LOGIN_FAILURE), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_inactive() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        when(alertConfigurationService.getConfiguration(AlertType.USER_ACCOUNT_DISABLED)).thenReturn(accountDisabledConfiguration);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(true);

        userAlertsService.triggerLoginEvents(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1", UserLoginErrorReason.SUSPENDED);

        verify(eventService).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), anyString(), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_active_eachLogin() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        when(alertConfigurationService.getConfiguration(AlertType.USER_ACCOUNT_DISABLED)).thenReturn(accountDisabledConfiguration);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(true);

        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.SUSPENDED);

        verify(eventService).enqueueEvent(eq(EventType.USER_ACCOUNT_DISABLED), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }

    @Test
    public void triggerLoginEventsTest_SUSPENDED_active_notEachLogin() {
        AccountDisabledModuleConfiguration accountDisabledConfiguration = mock(AccountDisabledModuleConfiguration.class);
        when(alertConfigurationService.getConfiguration(AlertType.USER_ACCOUNT_DISABLED)).thenReturn(accountDisabledConfiguration);
        when(accountDisabledConfiguration.shouldTriggerAccountDisabledAtEachLogin()).thenReturn(false);

        userAlertsService.triggerLoginEvents("user1", UserLoginErrorReason.SUSPENDED);

        verify(eventService).enqueueEvent(eq(EventType.USER_LOGIN_FAILURE), eq(UserEntityBase.Type.CONSOLE.getCode() + "/" + "user1"), any(EventProperties.class));
    }
}
