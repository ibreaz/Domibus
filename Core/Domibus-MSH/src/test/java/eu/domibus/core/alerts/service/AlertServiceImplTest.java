package eu.domibus.core.alerts.service;

import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.api.util.DateUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.dao.AlertDao;
import eu.domibus.core.alerts.dao.EventDao;
import eu.domibus.core.alerts.model.common.AlertCriteria;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.persist.StringEventProperty;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.model.service.MailModel;
import eu.domibus.core.converter.AlertCoreMapper;
import eu.domibus.core.scheduler.ReprogrammableService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.jms.Queue;
import java.text.ParseException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ALERT_RETRY_MAX_ATTEMPTS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ALERT_RETRY_TIME;
import static eu.domibus.core.alerts.configuration.common.AlertConfigurationServiceImpl.DOMIBUS_ALERT_SUPER_INSTANCE_NAME_SUBJECT;
import static eu.domibus.core.alerts.model.common.MessageEvent.MESSAGE_ID;
import static eu.domibus.core.alerts.model.common.MessageEvent.OLD_STATUS;
import static eu.domibus.core.alerts.service.AlertServiceImpl.*;
import static java.util.Optional.of;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class AlertServiceImplTest {

    public static final String SUBJECT = "subject";
    public static final String ALERT_DESCRIPTION_TEST = "Alert description";

    @InjectMocks
    AlertServiceImpl alertService;

    @Mock
    private EventDao eventDao;
    @Mock
    private AlertDao alertDao;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private AlertCoreMapper alertCoreMapper;
    @Mock
    private JMSManager jmsManager;
    @Mock
    private AlertConfigurationService alertConfigurationService;
    @Mock
    private ReprogrammableService reprogrammableService;
    @Mock
    private Queue alertMessageQueue;
    @Mock
    private ServerInfoService serverInfoService;
    @Mock
    private DomibusConfigurationService domibusConfigurationService;
    @Mock
    private DomainContextProvider domainContextProvider;

    @Test
    public void createAlertOnEvent() {
        AlertModuleConfiguration config = mock(AlertModuleConfiguration.class);
        final Event event = new Event();
        event.setEntityId(1);
        event.setType(EventType.MSG_STATUS_CHANGED);

        final eu.domibus.core.alerts.model.persist.Event eventEntity = new eu.domibus.core.alerts.model.persist.Event();
        when(eventDao.read(event.getEntityId())).thenReturn(eventEntity);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ALERT_RETRY_MAX_ATTEMPTS)).thenReturn(5);
        when(alertConfigurationService.getConfiguration(AlertType.MSG_STATUS_CHANGED)).thenReturn(config);
        when(config.isActive()).thenReturn(true);
        when(config.getAlertLevel(event)).thenReturn(AlertLevel.HIGH);

        alertService.createAlertOnEvent(event);

        ArgumentCaptor<eu.domibus.core.alerts.model.persist.Alert> alertCaptor = ArgumentCaptor.forClass(eu.domibus.core.alerts.model.persist.Alert.class);
        verify(alertDao, times(1)).create(alertCaptor.capture());
        eu.domibus.core.alerts.model.persist.Alert alert = alertCaptor.getValue();
        assertEquals(AlertType.MSG_STATUS_CHANGED, alert.getAlertType());
        assertEquals(0, alert.getAttempts());
        assertEquals(5, alert.getMaxAttempts());
        assertEquals(AlertStatus.SEND_ENQUEUED, alert.getAlertStatus());
        assertNotNull(alert.getCreationTime());
        assertNull(alert.getReportingTime());
        assertEquals(AlertLevel.HIGH, alert.getAlertLevel());
        assertTrue(alert.getEvents().contains(eventEntity));
        verify(alertCoreMapper, times(1)).alertPersistToAlertService(alert);
    }

    @Test
    public void createAlertOnPluginEvent() {
        Event event = mock(Event.class);
        Alert alert = mock(Alert.class);
        final eu.domibus.core.alerts.model.persist.Event eventEntity = new eu.domibus.core.alerts.model.persist.Event();
        when(event.getEntityId()).thenReturn(1L);
        when(event.getType()).thenReturn(EventType.PLUGIN);
        when(eventDao.read(event.getEntityId())).thenReturn(eventEntity);
        when(event.findOptionalProperty(ALERT_NAME)).thenReturn(of(ALERT_NAME));
        when(event.findOptionalProperty(ALERT_LEVEL)).thenReturn(of(AlertLevel.MEDIUM.name()));
        when(event.findOptionalProperty(ALERT_ACTIVE)).thenReturn(of(Boolean.TRUE.toString()));
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ALERT_RETRY_MAX_ATTEMPTS)).thenReturn(5);
        when(alertCoreMapper.alertPersistToAlertService(any(eu.domibus.core.alerts.model.persist.Alert.class))).thenReturn(alert);

        alertService.createAndEnqueueAlertOnPluginEvent(event);

        ArgumentCaptor<eu.domibus.core.alerts.model.persist.Alert> alertCaptor = ArgumentCaptor.forClass(eu.domibus.core.alerts.model.persist.Alert.class);
        verify(alertDao, times(1)).create(alertCaptor.capture());
        eu.domibus.core.alerts.model.persist.Alert createdAlert = alertCaptor.getValue();
        assertEquals(AlertType.PLUGIN, createdAlert.getAlertType());
        assertEquals(0, createdAlert.getAttempts());
        assertEquals(5, createdAlert.getMaxAttempts());
        assertEquals(AlertStatus.SEND_ENQUEUED, createdAlert.getAlertStatus());
        assertNotNull(createdAlert.getCreationTime());
        assertNull(createdAlert.getReportingTime());
        assertEquals(AlertLevel.MEDIUM, createdAlert.getAlertLevel());
        assertTrue(createdAlert.getEvents().contains(eventEntity));
    }

    @Test
    public void enqueueAlert() {
        Alert alert = new Alert();
        alertService.enqueueAlert(alert);
        verify(jmsManager).convertAndSendToQueue(alert, alertMessageQueue, ALERT_SELECTOR);
    }

    @Test
    public void getMailModelForAlert() {
        final String mailSubject = "Message failure";
        final String mailSubjectServerName = "localhost";
        final String messageId = "messageId";
        final long entityId = 1;
        final AlertType alertType = AlertType.MSG_STATUS_CHANGED;
        final AlertLevel alertLevel = AlertLevel.HIGH;

        Alert alert = new Alert();
        alert.setEntityId(entityId);

        final eu.domibus.core.alerts.model.persist.Alert persistedAlert = new eu.domibus.core.alerts.model.persist.Alert();
        persistedAlert.setAlertType(alertType);
        persistedAlert.setAlertLevel(alertLevel);

        final eu.domibus.core.alerts.model.persist.Event event = new eu.domibus.core.alerts.model.persist.Event();
        persistedAlert.addEvent(event);

        final StringEventProperty messageIdProperty = new StringEventProperty();
        messageIdProperty.setStringValue(messageId);
        event.addProperty(MESSAGE_ID.name(), messageIdProperty);

        final StringEventProperty oldStatusProperty = new StringEventProperty();
        oldStatusProperty.setStringValue(MessageStatus.SEND_ENQUEUED.name());
        event.addProperty(OLD_STATUS.name(), oldStatusProperty);

        when(alertDao.read(entityId)).thenReturn(persistedAlert);
        when(alertConfigurationService.getMailSubject(alertType)).thenReturn(mailSubject);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SUPER_INSTANCE_NAME_SUBJECT)).thenReturn(mailSubjectServerName);
        when(serverInfoService.getServerName()).thenReturn("server");
        when(domibusConfigurationService.isMultiTenantAware()).thenReturn(false);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(null);

        final MailModel<Map<String, String>> mailModelForAlert = alertService.getMailModelForAlert(alert);

        assertEquals(mailSubject + "[" + mailSubjectServerName + "]", mailModelForAlert.getSubject());
        assertEquals(alertType.getTemplate(), mailModelForAlert.getTemplatePath());
        final Map<String, String> model = mailModelForAlert.getModel();
        assertEquals(messageId, model.get(MESSAGE_ID.name()));
        assertEquals(MessageStatus.SEND_ENQUEUED.name(), model.get(OLD_STATUS.name()));
        assertEquals(alertLevel.name(), model.get(ALERT_LEVEL));
        assertNotNull(DateUtil.DEFAULT_FORMATTER.parse(model.get(REPORTING_TIME)));
        assertEquals("[" + alertType.getTitle() + "] ", model.get(DESCRIPTION));
    }

    @Test
    public void handleAlertStatusSuccess() {
        final Alert alert = new Alert();
        final long entityId = 1;
        alert.setEntityId(entityId);
        alert.setAlertStatus(AlertStatus.SUCCESS);
        eu.domibus.core.alerts.model.persist.Alert persistedAlert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        when(alertDao.read(entityId)).thenReturn(persistedAlert);
        when(persistedAlert.getAlertStatus()).thenReturn(AlertStatus.SUCCESS);

        alertService.handleAlertStatus(alert);

        verify(persistedAlert, times(1)).setAlertStatus(AlertStatus.SUCCESS);
        verify(reprogrammableService, times(1)).removeRescheduleInfo(persistedAlert);
        verify(persistedAlert, times(1)).setReportingTime(any(Date.class));
    }

    @Test
    @Disabled("Enable with EDELIVERY-15352")
    public void handleAlertStatusFailedWithRemainingAttempts() {
        final int nextAttemptInMinutes = 1;
        final Alert alert = new Alert();
        final long entityId = 1;
        alert.setEntityId(entityId);
        alert.setAlertStatus(AlertStatus.FAILED);
        eu.domibus.core.alerts.model.persist.Alert persistedAlert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        when(alertDao.read(entityId)).thenReturn(persistedAlert);
        when(persistedAlert.getAlertStatus()).thenReturn(AlertStatus.FAILED);
        when(persistedAlert.getAttempts()).thenReturn(0);
        when(persistedAlert.getMaxAttempts()).thenReturn(2);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ALERT_RETRY_TIME)).thenReturn(nextAttemptInMinutes);

        alertService.handleAlertStatus(alert);

        verify(persistedAlert, times(1)).setAlertStatus(AlertStatus.FAILED);
        verify(reprogrammableService, times(1)).setRescheduleInfo(eq(persistedAlert), any(Date.class));
        verify(persistedAlert, times(1)).setAttempts(1);
        verify(persistedAlert, times(1)).setAlertStatus(AlertStatus.RETRY);
    }

    @Test
    public void handleAlertStatus_notfound() {
        final Alert alert = new Alert();
        final long entityId = 1;
        alert.setEntityId(entityId);
        alert.setAlertStatus(AlertStatus.FAILED);
        when(alertDao.read(entityId)).thenReturn(null);
        alertService.handleAlertStatus(alert);
        // No further interactions expected
        verifyNoMoreInteractions(alertDao, reprogrammableService);
    }

    @Test
    @Disabled("Enable with EDELIVERY-15352")
    public void handleAlertStatusFailedWithNoMoreAttempts() throws ParseException {
        final Alert alert = new Alert();
        final long entityId = 1;
        alert.setEntityId(entityId);
        alert.setAlertStatus(AlertStatus.FAILED);
        eu.domibus.core.alerts.model.persist.Alert persistedAlert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        when(alertDao.read(entityId)).thenReturn(persistedAlert);
        when(persistedAlert.getAttempts()).thenReturn(1);
        when(persistedAlert.getMaxAttempts()).thenReturn(2);
        when(persistedAlert.getAlertStatus()).thenReturn(AlertStatus.FAILED);

        alertService.handleAlertStatus(alert);

        verify(persistedAlert, times(1)).setAlertStatus(AlertStatus.FAILED);
        verify(reprogrammableService, times(1)).removeRescheduleInfo(persistedAlert);
        verify(persistedAlert, times(1)).setReportingTimeFailure(any(Date.class));
        verify(persistedAlert, times(1)).setAttempts(2);
    }

    @Test
    public void retrieveAndResendFailedAlerts() {
        eu.domibus.core.alerts.model.persist.Alert firstRetryAlert = new eu.domibus.core.alerts.model.persist.Alert();
        firstRetryAlert.setEntityId(1);
        eu.domibus.core.alerts.model.persist.Alert secondRetryAlert = new eu.domibus.core.alerts.model.persist.Alert();
        secondRetryAlert.setEntityId(2);
        final Alert firstConvertedAlert = new Alert();
        final Alert secondConvertedAlert = new Alert();
        final List<eu.domibus.core.alerts.model.persist.Alert> alerts = Arrays.asList(firstRetryAlert, secondRetryAlert);
        when(alertDao.findRetryAlerts()).thenReturn(alerts);
        // AbstractBaseAuditEntity.equals() considers any two instances of the same class equal,
        // so a plain when(...).thenReturn(...) stub would match both alerts; use same() to
        // stub by reference identity instead.
        when(alertCoreMapper.alertPersistToAlertService(same(firstRetryAlert))).thenReturn(firstConvertedAlert);
        when(alertCoreMapper.alertPersistToAlertService(same(secondRetryAlert))).thenReturn(secondConvertedAlert);

        alertService.retrieveAndResendFailedAlerts(() -> false);

        ArgumentCaptor<Alert> alertCaptor = ArgumentCaptor.forClass(Alert.class);
        verify(jmsManager, times(2)).convertAndSendToQueue(alertCaptor.capture(), eq(alertMessageQueue), eq(ALERT_SELECTOR));
        assertSame(firstConvertedAlert, alertCaptor.getAllValues().get(0));
        assertSame(secondConvertedAlert, alertCaptor.getAllValues().get(1));
    }

    @Test
    public void findAlerts() {
        final AlertCriteria alertCriteria = new AlertCriteria();
        List<eu.domibus.core.alerts.model.persist.Alert> alerts = Collections.singletonList(new eu.domibus.core.alerts.model.persist.Alert());
        when(alertDao.filterAlerts(alertCriteria)).thenReturn(alerts);
        alertService.findAlerts(alertCriteria);
        verify(alertCoreMapper, times(1)).alertPersistListToAlertServiceList(alerts);
    }

    @Test
    public void countAlerts() {
        final AlertCriteria alertCriteria = new AlertCriteria();
        alertService.countAlerts(alertCriteria);
        verify(alertDao, times(1)).countAlerts(alertCriteria);
    }


    @Test
    public void updateAlertProcessed() {
        final Alert firstAlert = new Alert();
        final long firstEntityId = 1;
        firstAlert.setEntityId(firstEntityId);
        firstAlert.setProcessed(false);
        List<Alert> alerts = new ArrayList<>();
        alerts.add(firstAlert);
        final Alert secondAlert = new Alert();
        secondAlert.setProcessed(true);
        final long secondEntityId = 2;
        secondAlert.setEntityId(secondEntityId);
        alerts.add(secondAlert);
        alertService.updateAlertProcessed(alerts);
        ArgumentCaptor<Long> entityIdCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Boolean> processedCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(alertDao, times(2)).updateAlertProcessed(entityIdCaptor.capture(), processedCaptor.capture());
        List<Long> entityIds = entityIdCaptor.getAllValues();
        List<Boolean> processeds = processedCaptor.getAllValues();
        assertEquals(firstEntityId, entityIds.get(0));
        assertEquals(secondEntityId, entityIds.get(1));
        assertEquals(false, processeds.get(0));
        assertEquals(true, processeds.get(1));
    }

    @Test
    public void getSubject_config() {
        AlertType alertType = mock(AlertType.class);
        eu.domibus.core.alerts.model.persist.Event next = new eu.domibus.core.alerts.model.persist.Event();
        when(alertConfigurationService.getMailSubject(alertType)).thenReturn(SUBJECT);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SUPER_INSTANCE_NAME_SUBJECT)).thenReturn(SERVER_NAME);
        String finalSubject = alertService.getSubject(alertType, next);
        assertEquals(SUBJECT + "[" + SERVER_NAME + "]", finalSubject);
    }

    @Test
    public void getSubject_props() {
        AlertType alertType = mock(AlertType.class);
        eu.domibus.core.alerts.model.persist.Event next = new eu.domibus.core.alerts.model.persist.Event();
        StringEventProperty stringEventProperty = mock(StringEventProperty.class);
        next.addProperty(ALERT_SUBJECT, stringEventProperty);
        when(stringEventProperty.getValue()).thenReturn(ALERT_SUBJECT);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SUPER_INSTANCE_NAME_SUBJECT)).thenReturn(SERVER_NAME);
        String finalSubject = alertService.getSubject(alertType, next);
        assertEquals(ALERT_SUBJECT + "[" + SERVER_NAME + "]", finalSubject);
    }

    @Test
    public void getDescription() {
        eu.domibus.core.alerts.model.persist.Alert alert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        eu.domibus.core.alerts.model.persist.Event next = new eu.domibus.core.alerts.model.persist.Event();
        StringEventProperty stringEventProperty = mock(StringEventProperty.class);
        next.addProperty(ALERT_DESCRIPTION, stringEventProperty);
        AlertType alertType = mock(AlertType.class);
        when(alert.getAlertType()).thenReturn(alertType);
        when(alertType.getTitle()).thenReturn(ALERT_DESCRIPTION_TEST);
        when(stringEventProperty.getValue()).thenReturn(ALERT_DESCRIPTION);
        String finalDescription = alertService.getDescription(alert, next);
        assertEquals("[" + ALERT_DESCRIPTION_TEST + "] " + ALERT_DESCRIPTION, finalDescription);
    }

    @Test
    public void getDescription_3() {
        eu.domibus.core.alerts.model.persist.Alert alert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        eu.domibus.core.alerts.model.persist.Event next = new eu.domibus.core.alerts.model.persist.Event();
        StringEventProperty stringEventProperty = mock(StringEventProperty.class);
        StringEventProperty stringEventProperty1 = mock(StringEventProperty.class);
        StringEventProperty stringEventProperty2 = mock(StringEventProperty.class);
        next.addProperty(ALERT_DESCRIPTION, stringEventProperty);
        next.addProperty(ALERT_DESCRIPTION + "_1", stringEventProperty1);
        next.addProperty(ALERT_DESCRIPTION + "_2", stringEventProperty2);
        AlertType alertType = mock(AlertType.class);
        when(alert.getAlertType()).thenReturn(alertType);
        when(alertType.getTitle()).thenReturn(ALERT_DESCRIPTION_TEST);
        when(stringEventProperty.getValue()).thenReturn(ALERT_DESCRIPTION);
        when(stringEventProperty1.getValue()).thenReturn(ALERT_DESCRIPTION);
        when(stringEventProperty2.getValue()).thenReturn(ALERT_DESCRIPTION);
        String finalDescription = alertService.getDescription(alert, next);
        assertEquals("[" + ALERT_DESCRIPTION_TEST + "] " + ALERT_DESCRIPTION + ALERT_DESCRIPTION + ALERT_DESCRIPTION, finalDescription);
    }

    @Test
    public void getDescription_X() {
        eu.domibus.core.alerts.model.persist.Alert alert = mock(eu.domibus.core.alerts.model.persist.Alert.class);
        eu.domibus.core.alerts.model.persist.Event next = new eu.domibus.core.alerts.model.persist.Event();
        StringEventProperty stringEventProperty = mock(StringEventProperty.class);
        StringEventProperty stringEventProperty1 = mock(StringEventProperty.class);
        next.addProperty(ALERT_DESCRIPTION, stringEventProperty);
        next.addProperty(ALERT_DESCRIPTION + "_1", stringEventProperty1);
        AlertType alertType = mock(AlertType.class);
        when(alert.getAlertType()).thenReturn(alertType);
        when(alertType.getTitle()).thenReturn(ALERT_DESCRIPTION_TEST);
        when(stringEventProperty.getValue()).thenReturn(ALERT_DESCRIPTION);
        when(stringEventProperty1.getValue()).thenReturn("_1");
        String finalDescription = alertService.getDescription(alert, next);

        assertEquals("[" + ALERT_DESCRIPTION_TEST + "] " + ALERT_DESCRIPTION + "_1", finalDescription);
    }
}
