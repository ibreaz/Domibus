package eu.domibus.core.alerts.service;

import com.google.common.collect.Lists;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.configuration.generic.RepetitiveAlertConfiguration;
import eu.domibus.core.alerts.configuration.messaging.MessagingModuleConfiguration;
import eu.domibus.core.alerts.dao.EventDao;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.mapper.EventMapper;
import eu.domibus.core.alerts.model.persist.AbstractEventProperty;
import eu.domibus.core.alerts.model.persist.StringEventProperty;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.model.service.EventProperties;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.error.ErrorLogEntry;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.user.ui.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.jms.Queue;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;

import static eu.domibus.core.alerts.model.common.AccountEventKey.*;
import static eu.domibus.core.alerts.model.common.MessageEvent.*;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class EventServiceImplTest {

    @InjectMocks
    private EventServiceImpl eventService;

    @Mock
    private EventDao eventDao;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    private EventMapper eventMapper;

    @Mock
    private JMSManager jmsManager;

    @Mock
    private Queue alertMessageQueue;

    @Mock
    private AlertConfigurationService alertConfigurationService;

    @Test
    public void enqueueMessageEvent(@Mock MessagingModuleConfiguration configuration, @Mock UserMessage userMessage, @Mock MessageExchangeConfiguration exchangeConfig) throws EbMS3Exception {
        final String messageId = "messageId";
        final MessageStatus oldMessageStatus = MessageStatus.SEND_ENQUEUED;
        final MessageStatus newMessageStatus = MessageStatus.ACKNOWLEDGED;
        final MSHRole mshRole = MSHRole.SENDING;
        when(alertConfigurationService.getConfiguration(AlertType.MSG_STATUS_CHANGED)).thenReturn(configuration);
        when(configuration.isActive()).thenReturn(true);
        when(configuration.shouldMonitorMessageStatus(newMessageStatus)).thenReturn(true);
        when(userMessageDao.findByMessageId(messageId, mshRole)).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, mshRole, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(errorLogService.getErrorsForMessage(messageId, mshRole)).thenReturn(Lists.newArrayList());

        eventService.enqueueMessageStatusChangedEvent(messageId, oldMessageStatus, newMessageStatus, mshRole, ProcessingType.PUSH);
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.MSG_STATUS_CHANGED.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(oldMessageStatus.name(), event.getProperties().get(OLD_STATUS.name()).getValue());
        Assertions.assertEquals(newMessageStatus.name(), event.getProperties().get(NEW_STATUS.name()).getValue());
        Assertions.assertEquals(messageId, event.getProperties().get(MESSAGE_ID.name()).getValue());
        Assertions.assertEquals(mshRole.name(), event.getProperties().get(ROLE.name()).getValue());
    }

    @Test
    public void enqueueLoginFailureEvent(@Mock AlertModuleConfiguration configuration) throws ParseException {
        final String userName = "thomas";
        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        final Date loginTime = parser.parse("25/10/1977 00:00:00");
        final boolean accountDisabled = false;
        when(configuration.isActive()).thenReturn(true);
        when(alertConfigurationService.getConfiguration(AlertType.USER_LOGIN_FAILURE)).thenReturn(configuration);

        eventService.enqueueEvent(EventType.USER_LOGIN_FAILURE, userName, new EventProperties(userName, UserEntityBase.Type.CONSOLE, loginTime, accountDisabled));
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.USER_LOGIN_FAILURE.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(userName, event.getProperties().get(USER.name()).getValue());
        Assertions.assertEquals(loginTime, event.getProperties().get(LOGIN_TIME.name()).getValue());
        Assertions.assertEquals("false", event.getProperties().get(ACCOUNT_DISABLED.name()).getValue());

    }

    @Test
    public void enqueueAccountDisabledEvent(@Mock AlertModuleConfiguration configuration) throws ParseException {
        final String userName = "thomas";
        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        final Date loginTime = parser.parse("25/10/1977 00:00:00");
        when(configuration.isActive()).thenReturn(true);
        when(alertConfigurationService.getConfiguration(AlertType.USER_ACCOUNT_DISABLED)).thenReturn(configuration);

        eventService.enqueueEvent(EventType.USER_ACCOUNT_DISABLED, userName, new EventProperties(userName, UserEntityBase.Type.CONSOLE, loginTime, true));
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.USER_ACCOUNT_DISABLED.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(userName, event.getProperties().get(USER.name()).getValue());
        Assertions.assertEquals(loginTime, event.getProperties().get(LOGIN_TIME.name()).getValue());
        Assertions.assertEquals("true", event.getProperties().get(ACCOUNT_DISABLED.name()).getValue());
    }

    @Test
    public void enqueueAccountEnabledEvent(@Mock AlertModuleConfiguration configuration) throws ParseException {
        final String userName = "thomas";
        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        final Date loginTime = parser.parse("25/10/1977 00:00:00");
        when(configuration.isActive()).thenReturn(true);
        when(alertConfigurationService.getConfiguration(AlertType.USER_ACCOUNT_ENABLED)).thenReturn(configuration);

        eventService.enqueueEvent(EventType.USER_ACCOUNT_ENABLED, userName, new EventProperties(userName, UserEntityBase.Type.CONSOLE, loginTime, true));
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.USER_ACCOUNT_ENABLED.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(userName, event.getProperties().get(USER.name()).getValue());
        Assertions.assertEquals(loginTime, event.getProperties().get(LOGIN_TIME.name()).getValue());
        Assertions.assertEquals("true", event.getProperties().get(ACCOUNT_ENABLED.name()).getValue());
    }

    @Test
    public void enqueueImminentCertificateExpirationEvent(@Mock AlertModuleConfiguration configuration) throws ParseException {
        final String alias = "blue_gw";
        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        final Date expirationDate = parser.parse("25/10/1977 00:00:00");
        when(configuration.isActive()).thenReturn(true);
        when(alertConfigurationService.getConfiguration(AlertType.CERT_IMMINENT_EXPIRATION)).thenReturn(configuration);

        eventService.enqueueImminentCertificateExpirationEvent(alias, expirationDate);
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.CERT_IMMINENT_EXPIRATION.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(alias, event.getProperties().get("ALIAS").getValue());
        Assertions.assertEquals(expirationDate, event.getProperties().get("EXPIRATION_DATE").getValue());
    }

    @Test
    public void enqueueCertificateExpiredEvent(@Mock AlertModuleConfiguration configuration) throws ParseException {
        final String alias = "blue_gw";
        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        final Date expirationDate = parser.parse("25/10/1977 00:00:00");
        when(configuration.isActive()).thenReturn(true);
        when(alertConfigurationService.getConfiguration(AlertType.CERT_EXPIRED)).thenReturn(configuration);

        eventService.enqueueCertificateExpiredEvent(alias, expirationDate);
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), eq(EventType.CERT_EXPIRED.getQueueSelector()));
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(alias, event.getProperties().get("ALIAS").getValue());
        Assertions.assertEquals(expirationDate, event.getProperties().get("EXPIRATION_DATE").getValue());
    }

    @Test
    public void persistEvent() {
        Event event = new Event();

        eu.domibus.core.alerts.model.persist.Event persistedEvent = new eu.domibus.core.alerts.model.persist.Event();
        persistedEvent.setEntityId(1);
        final String key = "key";
        final StringEventProperty stringEventProperty = new StringEventProperty();
        stringEventProperty.setStringValue("value");
        stringEventProperty.setKey(key);
        persistedEvent.getProperties().put(key, stringEventProperty);
        when(eventMapper.eventServiceToEventPersist(event)).thenReturn(persistedEvent);
        eventService.persistEvent(event);
        ArgumentCaptor<eu.domibus.core.alerts.model.persist.Event> persistCaptor = ArgumentCaptor.forClass(eu.domibus.core.alerts.model.persist.Event.class);
        verify(eventDao).create(persistCaptor.capture());
        final AbstractEventProperty stringEventProperty1 = persistCaptor.getValue().getProperties().get(key);
        Assertions.assertEquals(key, stringEventProperty1.getKey());
        Assertions.assertEquals(persistedEvent.getType(), stringEventProperty1.getEvent().getType());
        Assertions.assertEquals(1, event.getEntityId());
    }

    @Test
    public void enrichMessageEvent(@Mock final UserMessage userMessage, @Mock final Party senderParty, @Mock final Party receiverParty,
            @Mock final MessageExchangeConfiguration exchangeConfig) throws EbMS3Exception {
        final Event event = new Event();
        final String messageId = "messageId";
        event.addStringKeyValue(MESSAGE_ID.name(), messageId);
        event.addStringKeyValue(ROLE.name(), "SENDING");
        event.addStringKeyValue(PROCESSING_TYPE.name(), "PUSH");
        final ErrorLogEntry errorLogEntry = new ErrorLogEntry();
        final String error_detail = "Error detail";
        errorLogEntry.setErrorDetail(error_detail);
        final String fromParty = "blue_gw";
        final String toParty = "red_gw";
        when(userMessageDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(exchangeConfig.getSenderParty()).thenReturn(fromParty);
        when(exchangeConfig.getReceiverParty()).thenReturn(toParty);
        when(errorLogService.getErrorsForMessage(messageId, MSHRole.SENDING)).thenReturn(Lists.newArrayList(errorLogEntry));
        eventService.enrichMessageEvent(event);
        Assertions.assertEquals(fromParty, event.getProperties().get(FROM_PARTY.name()).getValue());
        Assertions.assertEquals(toParty, event.getProperties().get(TO_PARTY.name()).getValue());
        Assertions.assertEquals(error_detail, event.getProperties().get(DESCRIPTION.name()).getValue());
    }

    @Test
    void enrichMessageEventWithIllegalArgumentExcption() {
        final Event event = new Event();
        final String messageId = "messageId";
        event.addStringKeyValue(MESSAGE_ID.name(), messageId);
        Assertions.assertThrows(IllegalArgumentException. class,() -> eventService.enrichMessageEvent(event));
    }

    @Test
    public void enqueuePasswordExpirationEvent(@Mock RepetitiveAlertConfiguration configuration) throws ParseException {
        int maxPasswordAge = 15;
        LocalDateTime passwordDate = LocalDateTime.of(2018, 10, 1, 21, 58, 59);
        final Date expirationDate = Date.from(LocalDateTime.of(2018, 10, 16, 0, 0, 0).atZone(ZoneOffset.UTC).toInstant());
        User user = initPasswordTestUser(passwordDate);
        eu.domibus.core.alerts.model.persist.Event persistedEvent = new eu.domibus.core.alerts.model.persist.Event();
        persistedEvent.setEntityId(1);
        persistedEvent.setType(EventType.PASSWORD_EXPIRED);
        when(alertConfigurationService.getConfiguration(AlertType.PASSWORD_EXPIRED)).thenReturn(configuration);
        when(configuration.isActive()).thenReturn(true);
        when(eventDao.findWithTypeAndPropertyValue(any(EventType.class), anyString(), anyString())).thenReturn(null);
        when(eventMapper.eventServiceToEventPersist(any(Event.class))).thenReturn(persistedEvent);

        eventService.enqueuePasswordExpirationEvent(EventType.PASSWORD_EXPIRED, user, maxPasswordAge);
        ArgumentCaptor<Event> eventCaptor = ArgumentCaptor.forClass(Event.class);
        InOrder inOrder = inOrder(jmsManager);
        inOrder.verify(jmsManager).convertAndSendToQueue(eventCaptor.capture(), eq(alertMessageQueue), anyString());
        Event event = eventCaptor.getValue();
        Assertions.assertEquals(user.getUserName(), event.getProperties().get("USER").getValue());
    }

    private User initPasswordTestUser(LocalDateTime passwordDate) {
        User user = new User();
        user.setEntityId(1234);
        user.setUserName("testuser1");
        user.setPasswordChangeDate(passwordDate);
        return user;
    }
}
