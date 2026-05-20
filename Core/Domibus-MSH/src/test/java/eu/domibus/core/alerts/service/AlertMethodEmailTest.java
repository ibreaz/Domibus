package eu.domibus.core.alerts.service;

import eu.domibus.core.alerts.configuration.global.CommonConfigurationManager;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.email.EmailDefaultService;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.model.service.MailModel;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashSet;
import java.util.Set;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class AlertMethodEmailTest {

    @InjectMocks
    AlertMethodEmail alertMethodEmail;

    @Mock
    private AlertService alertService;

    @Mock
    private EmailDefaultService emailService;

    @Mock
    private CommonConfigurationManager alertConfigurationManager;

    @Mock
    private UserDao userDao;

    @Test
    public void sendAlertNoUser() {
        Event event = new Event() {
            {
                setType(EventType.USER_LOGIN_FAILURE);
            }
        };
        Alert alert = setUp(event);

        alertMethodEmail.sendAlert(alert);
        MailModel mailModel;
        InOrder inOrder = inOrder(emailService, userDao);
        inOrder.verify(emailService).sendMail(mailModel = any(), "office@domibus.eu", "peppol@peppol.eu");

        inOrder.verify(userDao, times(0)).loadUserByUsername(anyString());
    }

    @Test
    public void sendAlertUserNotFound() {
        User user = new User() {
            {
                setUserName("admin");
                setEmail("admin@domibus.eu");
            }
        };
        Event event = new Event() {
            {
                setType(EventType.USER_LOGIN_FAILURE);
                addStringKeyValue("USER", "admin");
            }
        };
        Alert alert = setUp(event);
        when(userDao.loadUserByUsername("admin")).thenReturn(null);

        alertMethodEmail.sendAlert(alert);

        InOrder inOrder = inOrder(userDao, emailService);
        inOrder.verify(userDao).loadUserByUsername(anyString());

        inOrder.verify(emailService, times(0)).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("admin@domibus.eu"));
    }

    @Test
    public void sendAlert() {
        User user = new User() {
            {
                setUserName("admin");
                setEmail("admin@domibus.eu");
            }
        };
        Event event = new Event() {
            {
                setType(EventType.USER_LOGIN_FAILURE);
                addStringKeyValue("USER", "admin");
            }
        };
        Alert alert = setUp(event);
        when(userDao.loadUserByUsername("admin")).thenReturn(user);

        alertMethodEmail.sendAlert(alert);

        InOrder inOrder = inOrder(emailService);
        inOrder.verify(emailService).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("admin@domibus.eu"));
    }

    private Alert setUp(Event event) {

        Set<Event> events = new HashSet<Event>();
        events.add(event);

        Alert alert = new Alert() {
            {
                setEvents(events);
                setAlertType(AlertType.USER_LOGIN_FAILURE);
            }
        };
        return alert;
    }
}
