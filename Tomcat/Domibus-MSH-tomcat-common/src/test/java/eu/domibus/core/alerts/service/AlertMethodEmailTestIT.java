package eu.domibus.core.alerts.service;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.alerts.dao.AlertDao;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.model.service.MailModel;
import eu.domibus.core.email.EmailDefaultService;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import eu.domibus.core.user.ui.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ALERT_RECEIVER_EMAIL;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ALERT_SENDER_EMAIL;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * The {@link EmailDefaultService} is mocked at runtime (swapped into the {@link AlertMethodEmail} bean) rather than
 * through a nested {@code @Configuration} bean: the latter would be picked up by the {@code eu.domibus} component scan
 * and would replace the real {@link EmailDefaultService} in every test context. For the same reason no
 * {@code @TestPropertySource} is used here, so this test keeps sharing the common integration test application context.
 */
public class AlertMethodEmailTestIT extends AbstractTomcatTestIT {

    @Autowired
    private AlertMethodEmail alertMethodEmail;

    @Autowired
    private AlertDao alertDao;

    @Autowired
    private UserDao userDao;

    private final EmailDefaultService emailService = Mockito.mock(EmailDefaultService.class);

    private EmailDefaultService originalEmailService;

    private eu.domibus.core.alerts.model.persist.Alert persistedAlert;

    private User persistedUser;

    private String prevSenderEmail;
    private String prevReceiverEmail;

    @BeforeEach
    public void setUpAlertMailProperties() {
        AlertMethodEmail target = AopTestUtils.getUltimateTargetObject(alertMethodEmail);
        originalEmailService = (EmailDefaultService) ReflectionTestUtils.getField(target, "emailService");
        ReflectionTestUtils.setField(target, "emailService", emailService);

        Domain currentDomain = domainContextProvider.getCurrentDomain();
        prevSenderEmail = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_ALERT_SENDER_EMAIL);
        prevReceiverEmail = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_ALERT_RECEIVER_EMAIL);
        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_ALERT_SENDER_EMAIL, "office@domibus.eu");
        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_ALERT_RECEIVER_EMAIL, "peppol@peppol.eu");
    }

    @AfterEach
    public void cleanup() {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_ALERT_SENDER_EMAIL, prevSenderEmail);
        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_ALERT_RECEIVER_EMAIL, prevReceiverEmail);

        AlertMethodEmail target = AopTestUtils.getUltimateTargetObject(alertMethodEmail);
        ReflectionTestUtils.setField(target, "emailService", originalEmailService);
        Mockito.reset(emailService);

        if (persistedAlert != null) {
            alertDao.delete(persistedAlert);
            persistedAlert = null;
        }
        if (persistedUser != null) {
            executeInTransaction(() -> userDao.delete(Collections.singletonList(persistedUser)));
            persistedUser = null;
        }
    }

    @Test
    public void sendAlertNoUser() {
        Alert alert = createAndSaveAlert(EventType.USER_LOGIN_FAILURE, null);

        alertMethodEmail.sendAlert(alert);

        verify(emailService, times(1)).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("peppol@peppol.eu"));
        verifyNoMoreInteractions(emailService);
    }

    @Test
    public void sendAlertUserNotFound() {
        Alert alert = createAndSaveAlert(EventType.USER_LOGIN_FAILURE, "alertEmailUnknownUser");

        alertMethodEmail.sendAlert(alert);

        verify(emailService, times(1)).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("peppol@peppol.eu"));
        verify(emailService, never()).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("alertEmailUnknownUser@domibus.eu"));
        verifyNoMoreInteractions(emailService);
    }

    @Test
    public void sendAlert() {
        persistedUser = createUser("alertEmailUser", "alertEmailUser@domibus.eu");

        Alert alert = createAndSaveAlert(EventType.USER_LOGIN_FAILURE, "alertEmailUser");

        alertMethodEmail.sendAlert(alert);

        verify(emailService, times(1)).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("peppol@peppol.eu"));
        verify(emailService, times(1)).sendMail(any(MailModel.class), eq("office@domibus.eu"), eq("alertEmailUser@domibus.eu"));
    }

    private Alert createAndSaveAlert(EventType eventType, String userName) {
        eu.domibus.core.alerts.model.persist.Event eventEntity = new eu.domibus.core.alerts.model.persist.Event();
        eventEntity.setType(eventType);
        eventEntity.setReportingTime(new Date());

        eu.domibus.core.alerts.model.persist.Alert alertEntity = new eu.domibus.core.alerts.model.persist.Alert();
        alertEntity.setAlertType(AlertType.USER_LOGIN_FAILURE);
        alertEntity.setAlertStatus(AlertStatus.FAILED);
        alertEntity.setAlertLevel(AlertLevel.MEDIUM);
        alertEntity.setMaxAttempts(1);
        alertEntity.setCreationTime(new Date());
        alertEntity.setReportingTime(new Date());
        alertEntity.addEvent(eventEntity);
        alertDao.create(alertEntity);
        persistedAlert = alertEntity;

        Event event = new Event();
        event.setType(eventType);
        if (userName != null) {
            event.addStringKeyValue("USER", userName);
        }

        Alert alert = new Alert();
        alert.setEntityId(alertEntity.getEntityId());
        alert.setAlertType(AlertType.USER_LOGIN_FAILURE);
        Set<Event> events = new HashSet<>();
        events.add(event);
        alert.setEvents(events);
        return alert;
    }

    private User createUser(String name, String email) {
        User user = new User();
        user.setUserName(name);
        user.setPassword("test");
        UserRole userRole = new UserRole("ROLE_USER_" + name);
        executeInTransaction(() -> em.persist(userRole));
        user.addRole(userRole);
        user.setEmail(email);
        user.setActive(true);
        userDao.create(user);
        return user;
    }
}
