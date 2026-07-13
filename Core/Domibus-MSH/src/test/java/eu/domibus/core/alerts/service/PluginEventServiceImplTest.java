package eu.domibus.core.alerts.service;

import eu.domibus.api.alerts.AlertEvent;
import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.Event;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.jms.Queue;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ALERT_ACTIVE;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginEventServiceImplTest {


    public static final String ALERT_NAME = "AlertName";
    public static final String EMAIL_SUBJECT = "EmailSubject";
    public static final String EMAIL_BODY_300_LONG = "0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789" +
            "0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789" +
            "0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789";
    @InjectMocks
    private PluginEventServiceImpl eventService;

    @Mock
    private JMSManager jmsManager;

    @Mock
    private Queue alertMessageQueue;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void enqueueMessageEvent_empty(@Mock AlertEvent alertEvent) {

        when(alertEvent.getAlertLevel()).thenReturn(null);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(true);

        eventService.enqueueMessageEvent(alertEvent);

        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.PLUGIN.getQueueSelector()));
        Assertions.assertEquals(EventType.PLUGIN, eventCaptor.getValue().getType());
    }

    @Test
    public void enqueueMessageEvent_full(@Mock AlertEvent alertEvent) {
        Map<String, String> props = new HashMap<>();
        props.put("Test", "Test");
        when(alertEvent.getProperties()).thenReturn(props);
        when(alertEvent.getAlertLevel()).thenReturn(AlertLevel.MEDIUM);
        when(alertEvent.getEmailBody()).thenReturn(EMAIL_BODY_300_LONG);
        when(alertEvent.getName()).thenReturn("AlertName");
        when(alertEvent.getEmailSubject()).thenReturn("EmailSubject");
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(true);

        eventService.enqueueMessageEvent(alertEvent);

        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.PLUGIN.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(EventType.PLUGIN, event.getType());
        Assertions.assertEquals(AlertLevel.MEDIUM.name(), event.getProperties().get(AlertServiceImpl.ALERT_LEVEL).toString());
        Assertions.assertEquals(ALERT_NAME, event.getProperties().get(AlertServiceImpl.ALERT_NAME).toString());
        Assertions.assertEquals(Boolean.TRUE.toString(), event.getProperties().get(AlertServiceImpl.ALERT_ACTIVE).toString());
        Assertions.assertEquals(EMAIL_SUBJECT, event.getProperties().get(AlertServiceImpl.ALERT_SUBJECT).toString());
        Assertions.assertEquals(StringUtils.substring(EMAIL_BODY_300_LONG, 0, 255), event.getProperties().get(AlertServiceImpl.ALERT_DESCRIPTION).toString());
        Assertions.assertEquals(StringUtils.substring(EMAIL_BODY_300_LONG, 255), event.getProperties().get(AlertServiceImpl.ALERT_DESCRIPTION + "_1").toString());
    }
}