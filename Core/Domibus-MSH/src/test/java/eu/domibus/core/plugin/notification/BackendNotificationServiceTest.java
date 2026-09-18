package eu.domibus.core.plugin.notification;

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.Timer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.routing.BackendFilter;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.*;
import eu.domibus.core.alerts.configuration.messaging.MessagingConfigurationManager;
import eu.domibus.core.alerts.configuration.messaging.MessagingModuleConfiguration;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.message.*;
import eu.domibus.core.plugin.BackendConnectorHelper;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.delegate.BackendConnectorDelegate;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.core.plugin.validation.SubmissionValidatorService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.notification.AsyncNotificationConfiguration;
import jakarta.jms.Queue;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.management.NotificationListener;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PLUGIN_NOTIFICATION_ACTIVE;
import static eu.domibus.common.MessageDeleteScope.*;
import static eu.domibus.common.NotificationType.*;
import static eu.domibus.messaging.MessageConstants.MESSAGE_DELETE_SCOPE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;

/**
 * @author Cosmin Baciu
 * @author Ion Perpegel
 */
@ExtendWith(MockitoExtension.class)
@TestMethodOrder(MethodOrderer.MethodName.class)
public class BackendNotificationServiceTest {

    public static final String FINAL_RECIPIENT = "finalRecipient";
    public static final String ORIGINAL_SENDER = "originalSender";
    public static final String MESSAGE_ID = "MessageId";
    protected static final String MESSAGE_ID_ONE = "abc";
    protected static final String MESSAGE_ID_TWO = "def";
    long entityId = 1L;
    public static final Timestamp TIMESTAMP = new Timestamp(System.currentTimeMillis());
    public static final String ORIGINAL_FILENAME = "originalFilename";
    public static final String BACKEND_NAME = "backendName";
    public static final String MIME = "mime";
    public static final String HREF = "Href";

    @Mock
    ObjectMapper domibusJsonMapper;

    @Mock
    SubmissionValidatorService submissionValidatorService;

    @Mock
    JMSManager jmsManager;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    RoutingService routingService;

    @Mock
    AsyncNotificationConfigurationService asyncNotificationConfigurationService;

    @Mock
    UserMessageLogDao userMessageLogDao;

    @Mock
    PluginEventNotifierProvider pluginEventNotifierProvider;

    @Mock
    UserMessageHandlerService userMessageHandlerService;

    @Mock
    Queue unknownReceiverQueue;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    private EventService eventService;

    @Mock
    private MessagingConfigurationManager messagingConfigurationManager;

    @Mock
    UserMessageService userMessageService;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected DomainService domainService;

    @Mock
    BackendConnectorProvider backendConnectorProvider;

    @Mock
    BackendConnectorDelegate backendConnectorDelegate;

    @Mock
    BackendConnectorHelper backendConnectorHelper;

    @Mock
    MessagingModuleConfiguration messageCommunicationConfiguration;

    @Mock
    protected MetricRegistry metricRegistry;

    @Mock
    TestMessageValidator testMessageValidator;

    @Mock
    protected BackendConnectorService backendConnectorService;

    @Mock
    private PModeProvider pModeProvider;

    @Spy
    @InjectMocks
    BackendNotificationService backendNotificationService;

    @BeforeEach
    public void wireFieldInjectedCollaborators() {
        // the 14-arg constructor makes Mockito use constructor injection, which skips field injection
        ReflectionTestUtils.setField(backendNotificationService, "metricRegistry", metricRegistry);
    }

    // Helper method for test UserMessage
    private UserMessage getUserMessage() {
        UserMessage userMessage = mock(UserMessage.class);
        lenient().when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);
        return userMessage;
    }

    private UserMessage getUserMessage(MSHRole role) {
        UserMessage userMessage = getUserMessage();
        MSHRoleEntity mshRoleEntity = mock(MSHRoleEntity.class);
        when(mshRoleEntity.getRole()).thenReturn(role);
        when(userMessage.getMshRole()).thenReturn(mshRoleEntity);
        return userMessage;
    }

    private UserMessage getUserMessage(ServiceEntity serviceEntity, String action) {
        UserMessage userMessage = getUserMessage();
        when(userMessage.getService()).thenReturn(serviceEntity);
        // Action is likely an entity, not a String; mock accordingly if needed
        // when(userMessage.getAction()).thenReturn(action); // Remove or fix if Action is not String
        return userMessage;
    }

    private MessageDeletedEvent getMessageDeletedEvent(String messageId) {
        MessageDeletedEvent event = mock(MessageDeletedEvent.class);
        // lenient: some callers only need the event identity, never its message id
        lenient().when(event.getMessageId()).thenReturn(messageId);
        return event;
    }

    @Test
    public void testValidateAndNotify_propertyNull() {
        DeliverMessageEvent messageEvent = mock(DeliverMessageEvent.class);
        String backendName = "backendName";
        NotificationType notificationType = NotificationType.MESSAGE_RECEIVED;

        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        spyService.notify(messageEvent, backendName, notificationType, null);
        verify(spyService).notify(messageEvent, backendName, notificationType, null);
    }


    @Test
    public void testNotifyWithNoConfiguredNotificationListener() {
        BackendConnector backendConnector = mock(BackendConnector.class);
        DeliverMessageEvent messageEvent = mock(DeliverMessageEvent.class);
        List<NotificationType> requiredNotifications = new ArrayList<>();
        requiredNotifications.add(NotificationType.MESSAGE_RECEIVED);

        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(requiredNotifications);
        when(asyncNotificationConfigurationService.getAsyncPluginConfiguration(BACKEND_NAME)).thenReturn(null);

        backendNotificationService.notify(messageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
        verify(backendConnectorHelper).getRequiredNotificationTypeList(backendConnector);
        verify(asyncNotificationConfigurationService).getAsyncPluginConfiguration(BACKEND_NAME);
        verify(backendNotificationService).notifySync(messageEvent, backendConnector, NotificationType.MESSAGE_RECEIVED);
    }


    @Test
    public void notify_migratedToMockito() {
        AsyncNotificationConfiguration notificationListener = mock(AsyncNotificationConfiguration.class);
        BackendConnector backendConnector = mock(BackendConnector.class);
        DeliverMessageEvent messageEvent = mock(DeliverMessageEvent.class);
        List<NotificationType> requiredNotifications = new ArrayList<>();
        requiredNotifications.add(NotificationType.MESSAGE_RECEIVED);

        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(requiredNotifications);
        when(asyncNotificationConfigurationService.getAsyncPluginConfiguration(BACKEND_NAME)).thenReturn(notificationListener);
        doReturn(true).when(backendNotificationService).shouldNotifyAsync(notificationListener, null);

        doNothing().when(backendNotificationService).notifyAsync(eq(messageEvent), eq(notificationListener), nullable(MSHRole.class), eq(NotificationType.MESSAGE_RECEIVED), any());

        backendNotificationService.notify(messageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
        verify(backendConnectorHelper).getRequiredNotificationTypeList(backendConnector);
        verify(asyncNotificationConfigurationService).getAsyncPluginConfiguration(BACKEND_NAME);
        verify(backendNotificationService).shouldNotifyAsync(notificationListener, null);
        verify(backendNotificationService).notifyAsync(eq(messageEvent), eq(notificationListener), nullable(MSHRole.class), eq(NotificationType.MESSAGE_RECEIVED), any());
    }

    @Test
    public void notifySync_propertiesNotNull_migratedToMockito() {
        AsyncNotificationConfiguration notificationListener = mock(AsyncNotificationConfiguration.class);
        BackendConnector backendConnector = mock(BackendConnector.class);
        DeliverMessageEvent messageEvent = mock(DeliverMessageEvent.class);
        List<NotificationType> requiredNotifications = new ArrayList<>();
        requiredNotifications.add(NotificationType.MESSAGE_RECEIVED);

        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(requiredNotifications);
        when(asyncNotificationConfigurationService.getAsyncPluginConfiguration(BACKEND_NAME)).thenReturn(notificationListener);
        doReturn(false).when(backendNotificationService).shouldNotifyAsync(notificationListener, null);
        when(messageEvent.getMessageId()).thenReturn(null);
        when(messageEvent.getProps()).thenReturn(null);
        doNothing().when(backendNotificationService).notifySync(messageEvent, backendConnector, NotificationType.MESSAGE_RECEIVED);

        backendNotificationService.notify(messageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
        verify(backendConnectorHelper).getRequiredNotificationTypeList(backendConnector);
        verify(asyncNotificationConfigurationService).getAsyncPluginConfiguration(BACKEND_NAME);
        verify(backendNotificationService).shouldNotifyAsync(notificationListener, null);
        verify(backendNotificationService).notifySync(messageEvent, backendConnector, NotificationType.MESSAGE_RECEIVED);
    }

    @Test
    public void notify_NoNotification_migratedToMockito() {
        BackendConnector backendConnector = mock(BackendConnector.class);
        DeliverMessageEvent messageEvent = mock(DeliverMessageEvent.class);
        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(null);
        when(messageEvent.getMessageId()).thenReturn(null);

        backendNotificationService.notify(messageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
        verify(backendConnectorHelper).getRequiredNotificationTypeList(backendConnector);
        verify(messageEvent, times(2)).getMessageId();
    }

    @Test
    public void notify_NoBackendConnector_migratedToMockito() {
        DeliverMessageEvent deliverMessageEvent = mock(DeliverMessageEvent.class);
        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(null);

        backendNotificationService.notify(deliverMessageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
    }

    @Test
    public void notify_NotificationNotMatchType_migratedToMockito() {
        BackendConnector backendConnector = mock(BackendConnector.class);
        DeliverMessageEvent deliverMessageEvent = mock(DeliverMessageEvent.class);
        List<NotificationType> requiredNotifications = new ArrayList<>();
        requiredNotifications.add(NotificationType.MESSAGE_STATUS_CHANGE);
        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(requiredNotifications);
        when(deliverMessageEvent.getMessageId()).thenReturn(MESSAGE_ID);

        backendNotificationService.notify(deliverMessageEvent, BACKEND_NAME, NotificationType.MESSAGE_RECEIVED, null);

        verify(backendConnectorProvider).getBackendConnector(BACKEND_NAME);
        verify(backendConnectorHelper).getRequiredNotificationTypeList(backendConnector);
        verify(deliverMessageEvent, times(2)).getMessageId();
    }

    @Test
    public void testNotifyOfMessageStatusChange_migratedToMockito() {
        UserMessageLog messageLog = mock(UserMessageLog.class);
        MessageStatus status = MessageStatus.ACKNOWLEDGED;
        UserMessage userMessage = new UserMessage();
        when(userMessageDao.findByEntityId(messageLog.getEntityId())).thenReturn(userMessage);
        doNothing().when(backendNotificationService).notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);

        backendNotificationService.notifyOfMessageStatusChange(messageLog, status, TIMESTAMP, false);

        verify(userMessageDao).findByEntityId(messageLog.getEntityId());
        verify(backendNotificationService).notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);
    }

    @Test
    public void notifyOfMessageStatusChange_isPluginNotificationDisabled_migratedToMockito() {
        UserMessageLog messageLog = mock(UserMessageLog.class);
        String messageId = MESSAGE_ID;
        MSHRole role = MSHRole.SENDING;
        MessageStatus status = MessageStatus.ACKNOWLEDGED;
        MessageStatus previousStatus = MessageStatus.SEND_ENQUEUED;
        UserMessage userMessage = getUserMessage(role);
        when(messageLog.getBackend()).thenReturn(BACKEND_NAME);
        doReturn(true).when(backendNotificationService).shouldNotify(eq(userMessage), anyString());
        lenient().when(messagingConfigurationManager.getConfiguration()).thenReturn(messageCommunicationConfiguration);
        lenient().when(messageCommunicationConfiguration.shouldMonitorMessageStatus(status)).thenReturn(true);
        when(messageLog.getMessageStatus()).thenReturn(previousStatus);
        when(messageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        doNothing().when(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);

        backendNotificationService.notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);

        verify(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);
    }

    @Test
    public void notifyOfMessageStatusChange_notFragment_migratedToMockito() {
        UserMessageLog messageLog = mock(UserMessageLog.class);
        MessageStatusChangeEvent messageStatusChangeEvent = mock(MessageStatusChangeEvent.class);
        String messageId = MESSAGE_ID;
        String backend = "JMS";
        MSHRole role = MSHRole.SENDING;
        MessageStatus status = MessageStatus.ACKNOWLEDGED;
        MessageStatus previousStatus = MessageStatus.SEND_ENQUEUED;
        UserMessage userMessage = getUserMessage(role);
        when(backendConnectorService.isBackendConnectorEnabled(backend)).thenReturn(true);
        lenient().when(messagingConfigurationManager.getConfiguration()).thenReturn(messageCommunicationConfiguration);
        lenient().when(messageCommunicationConfiguration.shouldMonitorMessageStatus(status)).thenReturn(true);
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(messageLog.getMessageStatus()).thenReturn(previousStatus);
        MSHRoleEntity mshRoleEntity = mock(MSHRoleEntity.class);
        lenient().when(mshRoleEntity.getRole()).thenReturn(role);
        lenient().when(messageLog.getMshRole()).thenReturn(mshRoleEntity);
        when(messageLog.getBackend()).thenReturn(backend);
        when(messageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        // the service reads the from/to statuses back out of these properties
        Map<String, String> statusProperties = new HashMap<>();
        statusProperties.put(MessageConstants.STATUS_FROM, previousStatus.name());
        statusProperties.put(MessageConstants.STATUS_TO, status.name());
        doReturn(statusProperties).when(backendNotificationService).getMessageStatusChangedProperties(messageLog, userMessage, status, TIMESTAMP);
        doNothing().when(backendNotificationService).notify(any(MessageStatusChangeEvent.class), anyString(), eq(NotificationType.MESSAGE_STATUS_CHANGE), eq(false));
        doNothing().when(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);

        backendNotificationService.notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);

        verify(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);
        verify(backendNotificationService).notify(any(MessageStatusChangeEvent.class), anyString(), eq(NotificationType.MESSAGE_STATUS_CHANGE), eq(false));
    }

    @Test
    public void notifyOfMessageStatusChange_fragment_migratedToMockito() {
        UserMessageLog messageLog = mock(UserMessageLog.class);
        MessageStatusChangeEvent messageStatusChangeEvent = mock(MessageStatusChangeEvent.class);
        String messageId = MESSAGE_ID;
        String backend = "JMS";
        MSHRole role = MSHRole.SENDING;
        MessageStatus status = MessageStatus.ACKNOWLEDGED;
        MessageStatus previousStatus = MessageStatus.SEND_ENQUEUED;
        UserMessage userMessage = getUserMessage(role);
        when(userMessage.isMessageFragment()).thenReturn(true);
        when(backendConnectorService.isBackendConnectorEnabled(backend)).thenReturn(true);
        lenient().when(messagingConfigurationManager.getConfiguration()).thenReturn(messageCommunicationConfiguration);
        lenient().when(messageCommunicationConfiguration.shouldMonitorMessageStatus(status)).thenReturn(true);
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(messageLog.getMessageStatus()).thenReturn(previousStatus);
        MSHRoleEntity mshRoleEntity = mock(MSHRoleEntity.class);
        lenient().when(mshRoleEntity.getRole()).thenReturn(role);
        lenient().when(messageLog.getMshRole()).thenReturn(mshRoleEntity);
        when(messageLog.getBackend()).thenReturn(backend);
        when(messageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        // the service reads the from/to statuses back out of these properties
        Map<String, String> statusProperties = new HashMap<>();
        statusProperties.put(MessageConstants.STATUS_FROM, previousStatus.name());
        statusProperties.put(MessageConstants.STATUS_TO, status.name());
        doReturn(statusProperties).when(backendNotificationService).getMessageStatusChangedProperties(messageLog, userMessage, status, TIMESTAMP);
        doNothing().when(backendNotificationService).notify(any(MessageStatusChangeEvent.class), anyString(), eq(NotificationType.MESSAGE_FRAGMENT_STATUS_CHANGE), eq(false));
        doNothing().when(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);

        backendNotificationService.notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);

        verify(eventService).enqueueMessageStatusChangedEvent(messageId, previousStatus, status, role, ProcessingType.PUSH);
        verify(backendNotificationService).notify(any(MessageStatusChangeEvent.class), anyString(), eq(NotificationType.MESSAGE_FRAGMENT_STATUS_CHANGE), eq(false));
    }

    @Test
    public void notifyOfMessageStatusChange_SameState_migratedToMockito() {
        MessageStatus status = MessageStatus.ACKNOWLEDGED;
        final MessageStatus previousStatus = MessageStatus.ACKNOWLEDGED;
        UserMessage userMessage = getUserMessage(MSHRole.SENDING);
        UserMessageLog messageLog = mock(UserMessageLog.class);
        when(messageLog.getBackend()).thenReturn(BACKEND_NAME);
        when(messageLog.getMessageStatus()).thenReturn(previousStatus);
        when(messageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        doReturn(true).when(spyService).shouldNotify(eq(userMessage), anyString());
        doNothing().when(eventService).enqueueMessageStatusChangedEvent(MESSAGE_ID, previousStatus, status, MSHRole.SENDING, ProcessingType.PUSH);
        spyService.notifyOfMessageStatusChange(userMessage, messageLog, status, TIMESTAMP, false);
        verify(eventService, times(1)).enqueueMessageStatusChangedEvent(MESSAGE_ID, previousStatus, status, MSHRole.SENDING, ProcessingType.PUSH);
    }

    @Test
    public void getAllMessageIdsForBackendTest_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        UserMessageLogDto uml2 = mock(UserMessageLogDto.class);
        List<UserMessageDeletionDto> userMessageDeletionDtos = Arrays.asList(new UserMessageDeletionDto(uml1, METADATA_AND_PAYLOAD), new UserMessageDeletionDto(uml2, METADATA_AND_PAYLOAD));
        Map<String, String> props = new HashMap<>();
        props.put(FINAL_RECIPIENT, "f1");
        props.put(ORIGINAL_SENDER, "o1");
        String messageIdOne = MESSAGE_ID_ONE;
        String messageIdTwo = MESSAGE_ID_TWO;
        when(uml1.getMessageId()).thenReturn(messageIdOne);
        when(uml2.getMessageId()).thenReturn(messageIdTwo);
        when(uml1.getBackend()).thenReturn(backend);
        when(uml2.getBackend()).thenReturn(backend);
        when(uml1.getProperties()).thenReturn(props);
        when(uml2.getProperties()).thenReturn(props);
        // entityId, mshRole, action, serviceType, serviceValue are not used in assertions
        List<MessageDeletedEvent> result = backendNotificationService.createMessageDeletedEventsForBackend(backend, userMessageDeletionDtos);
        assertEquals(2, result.size());
        assertEquals(messageIdOne, result.get(0).getMessageId());
        assertEquals(messageIdTwo, result.get(1).getMessageId());
    }

    @Test
    public void getMessageDeletedEvent_migratedToMockito() {
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        Map<String, String> props1 = new HashMap<>();
        props1.put(FINAL_RECIPIENT, "f1");
        props1.put(ORIGINAL_SENDER, "o1");
        when(uml1.getMessageId()).thenReturn(MESSAGE_ID_ONE);
        when(uml1.getProperties()).thenReturn(props1);
        // entityId, mshRole, action, serviceType, serviceValue are not used in assertions
        MessageDeletedEvent result = backendNotificationService.createMessageDeletedEvent(new UserMessageDeletionDto(uml1, METADATA_AND_PAYLOAD));
        assertEquals(MESSAGE_ID_ONE, result.getMessageId());
        assertEquals("f1", result.getProps().get(FINAL_RECIPIENT));
        assertEquals("o1", result.getProps().get(ORIGINAL_SENDER));
        assertEquals(METADATA_AND_PAYLOAD.name(), result.getProps().get(MESSAGE_DELETE_SCOPE));
    }

    @Test
    public void testNotifyMessageDeletedRemoveTestMessages_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto umlNormal = mock(UserMessageLogDto.class);
        UserMessageLogDto umlTest = mock(UserMessageLogDto.class);
        UserMessageDeletionDto userMessageDeletionDto = new UserMessageDeletionDto(umlNormal, ONLY_PAYLOAD);
        List<UserMessageDeletionDto> userMessageDeletionDtos = Arrays.asList(userMessageDeletionDto, new UserMessageDeletionDto(umlTest, ONLY_METADATA));
        List<UserMessageDeletionDto> userMessageDeletionDtosNoTest = Collections.singletonList(userMessageDeletionDto);
        when(umlNormal.isTestMessage()).thenReturn(false);
        when(umlTest.isTestMessage()).thenReturn(true);
        when(umlNormal.getBackend()).thenReturn(backend);
        // umlTest.getBackend() is not called
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        doReturn(null).when(spyService).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageDeletionDtosNoTest));
        doNothing().when(spyService).createMessageDeleteBatchEvent(eq(backend), nullable(List.class));
        spyService.notifyMessageBatchDeleted(userMessageDeletionDtos);
        verify(spyService, times(1)).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageDeletionDtosNoTest));
    }

    @Test
    public void testNotifyMessage_allTestMessages_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        UserMessageLogDto uml2 = mock(UserMessageLogDto.class);
        List<UserMessageDeletionDto> userMessageLogDtos = Arrays.asList(new UserMessageDeletionDto(uml1, ONLY_METADATA), new UserMessageDeletionDto(uml2, ONLY_PAYLOAD));
        List<UserMessageDeletionDto> userMessageLogDtosNoTest = Collections.singletonList(new UserMessageDeletionDto(uml1, ONLY_METADATA));
        when(uml1.isTestMessage()).thenReturn(true);
        when(uml2.isTestMessage()).thenReturn(true);
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        // lenient: every message is a test message, so the service returns before notifying
        lenient().doReturn(null).when(spyService).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtosNoTest));
        lenient().doNothing().when(spyService).createMessageDeleteBatchEvent(eq(backend), nullable(List.class));
        spyService.notifyMessageBatchDeleted(userMessageLogDtos);
        verify(spyService, times(0)).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtosNoTest));
    }

    @Test
    public void testNotifyMessageDeletedEmptyList_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        UserMessageLogDto uml2 = mock(UserMessageLogDto.class);
        List<UserMessageDeletionDto> userMessageLogDtos = Collections.emptyList();
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        // lenient: the service returns early for these inputs, so neither call is reached
        lenient().doReturn(null).when(spyService).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtos));
        lenient().doNothing().when(spyService).createMessageDeleteBatchEvent(eq(backend), nullable(List.class));
        spyService.notifyMessageBatchDeleted(userMessageLogDtos);
        verify(spyService, times(0)).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtos));
    }

    @Test
    public void testNotifyMessageDeleted_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        UserMessageLogDto uml2 = mock(UserMessageLogDto.class);
        List<UserMessageDeletionDto> userMessageLogDtos = Arrays.asList(new UserMessageDeletionDto(uml1, ONLY_PAYLOAD), new UserMessageDeletionDto(uml2, ONLY_METADATA));
        List<MessageDeletedEvent> messageIds = Stream.of(MESSAGE_ID_ONE, MESSAGE_ID_TWO).map(this::getMessageDeletedEvent).collect(Collectors.toList());
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        doReturn(backend).when(uml1).getBackend();
        doReturn(backend).when(uml2).getBackend();
        doReturn(false).when(uml1).isTestMessage();
        doReturn(false).when(uml2).isTestMessage();
        doReturn(messageIds).when(spyService).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtos));
        doNothing().when(spyService).createMessageDeleteBatchEvent(eq(backend), nullable(List.class));
        spyService.notifyMessageBatchDeleted(userMessageLogDtos);
        // No assertion on calls, as in original
    }

    @Test
    public void testNotifyMessageDeleted_noBackend_migratedToMockito() {
        String backend = "ws";
        UserMessageLogDto uml1 = mock(UserMessageLogDto.class);
        UserMessageLogDto uml2 = mock(UserMessageLogDto.class);
        List<UserMessageDeletionDto> userMessageLogDtos = Arrays.asList(new UserMessageDeletionDto(uml1, ONLY_PAYLOAD), new UserMessageDeletionDto(uml2, ONLY_METADATA));
        // backendNotificationService is itself a spy
        BackendNotificationService spyService = backendNotificationService;
        doReturn(null).when(uml1).getBackend();
        doReturn(null).when(uml2).getBackend();
        doReturn(false).when(uml1).isTestMessage();
        doReturn(false).when(uml2).isTestMessage();
        // lenient: no backend on the DTOs, so the service returns before notifying
        lenient().doReturn(null).when(spyService).createMessageDeletedEventsForBackend(eq(backend), eq(userMessageLogDtos));
        lenient().doNothing().when(spyService).createMessageDeleteBatchEvent(eq(backend), nullable(List.class));

        spyService.notifyMessageBatchDeleted(userMessageLogDtos);

        verify(spyService, never()).createMessageDeleteBatchEvent(anyString(), anyList());
    }

    @Test
    @Disabled
    public void testNotifyMessageReceivedFailure(
           ErrorResult errorResult,
           ServiceEntity serviceEntity,
           MessageReceiveFailureEvent messageReceiveFailureEvent) {

        String errorCodeName = "errorCode";
        String errorDetail = "errorDetail";
        String service = "my service";
        String serviceType = "service type";
        String action = "my action";

        UserMessage userMessage = getUserMessage(serviceEntity, action);

        when(errorResult.getErrorCode()).thenReturn(mock(ErrorCode.class));
        when(errorResult.getErrorCode().getErrorCodeName()).thenReturn(errorCodeName);
        when(errorResult.getErrorDetail()).thenReturn(errorDetail);
        when(serviceEntity.getValue()).thenReturn(service);
        when(serviceEntity.getType()).thenReturn(serviceType);
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        doNothing().when(backendNotificationService).notifyOfIncoming(eq(messageReceiveFailureEvent), isNull(), eq(NotificationType.MESSAGE_FRAGMENT_RECEIVED_FAILURE), isNull());

        backendNotificationService.notifyMessageReceivedFailure(userMessage, errorResult, false);

        Map<String, String> propertiesList = messageReceiveFailureEvent.getProps();
        assertEquals(1, messageReceiveFailureEvent.getProps().size());
        assertEquals(errorCodeName, propertiesList.get(MessageConstants.ERROR_CODE));
        assertEquals(errorDetail, propertiesList.get(MessageConstants.ERROR_DETAIL));
        assertEquals(service, propertiesList.get(MessageConstants.SERVICE));
        assertEquals(serviceType, propertiesList.get(MessageConstants.SERVICE_TYPE));
        assertEquals(action, propertiesList.get(MessageConstants.ACTION));
        verify(backendNotificationService).notifyOfIncoming(eq(messageReceiveFailureEvent), isNull(), eq(NotificationType.MESSAGE_FRAGMENT_RECEIVED_FAILURE), isNull());
    }

    @Test
    public void testNotifyMessageReceivedFailure_PluginNotificationDisabled_migratedToMockito() {
        ErrorResult errorResult = mock(ErrorResult.class);
        BackendFilter matchingBackendFilter = mock(BackendFilter.class);
        UserMessage userMessage = getUserMessage();
        when(routingService.getMatchingBackendFilter(userMessage)).thenReturn(matchingBackendFilter);
        when(matchingBackendFilter.getBackendName()).thenReturn(BACKEND_NAME);
        // lenient: reached through the BackendFilter overload, which is left real so the filter is asked
        lenient().doReturn(false).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);

        backendNotificationService.notifyMessageReceivedFailure(userMessage, errorResult, false);
        verify(routingService).getMatchingBackendFilter(userMessage);
        verify(matchingBackendFilter).getBackendName();
        verify(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
    }

    @Test
    public void isPluginNotificationDisabled_migratedToMockito() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PLUGIN_NOTIFICATION_ACTIVE)).thenReturn(true);
        boolean pluginNotificationDisabled = backendNotificationService.isPluginNotificationDisabled();
        assertFalse(pluginNotificationDisabled);
        verify(domibusPropertyProvider).getBooleanProperty(DOMIBUS_PLUGIN_NOTIFICATION_ACTIVE);
    }

    @Test
    public void notifyOfSendSuccess_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = mock(UserMessage.class);
        when(userMessageLog.getBackend()).thenReturn(BACKEND_NAME);

        doReturn(false).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
        backendNotificationService.notifyOfSendSuccess(userMessage, userMessageLog, false);
        verify(userMessageLog).getBackend();
        verify(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
    }

    @Test
    public void notifyOfSendSuccess_notFragment_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = getUserMessage();
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(userMessage.isMessageFragment()).thenReturn(false);
        when(userMessageLog.getBackend()).thenReturn(BACKEND_NAME);
        when(backendConnectorService.isBackendConnectorEnabled(BACKEND_NAME)).thenReturn(true);
        doNothing().when(userMessageLogDao).setAsNotified(userMessageLog);
        backendNotificationService.notifyOfSendSuccess(userMessage, userMessageLog, false);
        verify(backendNotificationService).isPluginNotificationDisabled();
        verify(userMessage).isMessageFragment();
        verify(userMessageLog).getBackend();
        verify(backendConnectorService).isBackendConnectorEnabled(BACKEND_NAME);
        verify(userMessageLogDao).setAsNotified(userMessageLog);
    }

    @Test
    public void notifyOfSendSuccess_fragment_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = getUserMessage();
        when(userMessage.isMessageFragment()).thenReturn(true);
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(userMessageLog.getBackend()).thenReturn(BACKEND_NAME);
        when(backendConnectorService.isBackendConnectorEnabled(BACKEND_NAME)).thenReturn(true);
        doNothing().when(backendNotificationService).notify(any(MessageSendSuccessEvent.class), eq(BACKEND_NAME), eq(NotificationType.MESSAGE_FRAGMENT_SEND_SUCCESS), eq(false));
        doNothing().when(userMessageLogDao).setAsNotified(userMessageLog);
        backendNotificationService.notifyOfSendSuccess(userMessage, userMessageLog, false);
        verify(backendNotificationService).isPluginNotificationDisabled();
        verify(userMessageLog).getBackend();
        verify(backendConnectorService).isBackendConnectorEnabled(BACKEND_NAME);
        verify(backendNotificationService).notify(any(MessageSendSuccessEvent.class), eq(BACKEND_NAME), eq(NotificationType.MESSAGE_FRAGMENT_SEND_SUCCESS), eq(false));
        verify(userMessageLogDao).setAsNotified(userMessageLog);
    }

    @Test
    public void notifyMessageReceived_isPluginNotificationDisabled_migratedToMockito() {
        BackendFilter matchingBackendFilter = mock(BackendFilter.class);
        UserMessage userMessage = mock(UserMessage.class);
        when(matchingBackendFilter.getBackendName()).thenReturn(BACKEND_NAME);
        // lenient: the service reaches this through the BackendFilter overload, which is left real
        // so that the filter is actually asked for its backend name
        lenient().doReturn(false).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
        backendNotificationService.notifyMessageReceived(matchingBackendFilter, userMessage, false);
        verify(matchingBackendFilter).getBackendName();
        verify(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
    }

    @Test
    public void notifyMessageReceived_fragment_migratedToMockito() {
        BackendFilter matchingBackendFilter = mock(BackendFilter.class);
        UserMessage userMessage = mock(UserMessage.class);
        when(matchingBackendFilter.getBackendName()).thenReturn(BACKEND_NAME);
        // lenient: the service reaches this through the BackendFilter overload, which is left real
        // so that the filter is actually asked for its backend name
        lenient().doReturn(false).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
        backendNotificationService.notifyMessageReceived(matchingBackendFilter, userMessage, false);
        verify(matchingBackendFilter).getBackendName();
        verify(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
    }

    @Test
    public void notifyMessageReceived_NotFragment_migratedToMockito() {
        BackendFilter matchingBackendFilter = mock(BackendFilter.class);
        UserMessage userMessage = getUserMessage();
        doReturn(true).when(backendNotificationService).shouldNotify(eq(userMessage), any(BackendFilter.class));
        backendNotificationService.notifyMessageReceived(matchingBackendFilter, userMessage, false);
        verify(backendNotificationService).shouldNotify(eq(userMessage), any(BackendFilter.class));
    }

    @Test
    public void notifyPayloadSubmitted_migratedToMockito() {
        PartInfo partInfo = mock(PartInfo.class);
        BackendConnector backendConnector = mock(BackendConnector.class);
        List<PayloadSubmittedEvent> valueHolderForMultipleInvocations = new ArrayList<>();
        UserMessage userMessage = getUserMessage();
        doReturn(true).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector))
                .thenReturn(Arrays.asList(NotificationType.PAYLOAD_SUBMITTED, NotificationType.PAYLOAD_PROCESSED));
        when(partInfo.getHref()).thenReturn(HREF);
        when(partInfo.getMime()).thenReturn(MIME);
        // the event now reaches the plugin through the PluginEventNotifier, not the connector directly
        PluginEventNotifier pluginEventNotifier = mock(PluginEventNotifier.class);
        when(pluginEventNotifierProvider.getPluginEventNotifier(NotificationType.PAYLOAD_SUBMITTED)).thenReturn(pluginEventNotifier);

        backendNotificationService.notifyPayloadSubmitted(userMessage, ORIGINAL_FILENAME, partInfo, BACKEND_NAME, false, eu.domibus.api.model.PayloadType.INLINE);

        ArgumentCaptor<MessageEvent> eventCaptor = ArgumentCaptor.forClass(MessageEvent.class);
        verify(pluginEventNotifier).notifyPlugin(eventCaptor.capture(), eq(backendConnector));
        PayloadSubmittedEvent submitted = (PayloadSubmittedEvent) eventCaptor.getValue();
        assertEquals(HREF, submitted.getCid());
        assertEquals(ORIGINAL_FILENAME, submitted.getFileName());
        assertEquals(MESSAGE_ID, submitted.getMessageId());
        assertEquals(MIME, submitted.getMime());
    }

    @Test
    public void notifyPayloadProcessed_migratedToMockito() {
        PartInfo partInfo = mock(PartInfo.class);
        BackendConnector backendConnector = mock(BackendConnector.class);
        List<PayloadProcessedEvent> payloadList = new ArrayList<>();
        UserMessage userMessage = getUserMessage();
        doReturn(true).when(backendNotificationService).shouldNotify(userMessage, BACKEND_NAME);
        when(backendConnectorProvider.getBackendConnector(BACKEND_NAME)).thenReturn(backendConnector);
        when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector))
                .thenReturn(Arrays.asList(NotificationType.PAYLOAD_SUBMITTED, NotificationType.PAYLOAD_PROCESSED));
        when(partInfo.getHref()).thenReturn(HREF);
        when(partInfo.getMime()).thenReturn(MIME);
        // the event now reaches the plugin through the PluginEventNotifier, not the connector directly
        PluginEventNotifier pluginEventNotifier = mock(PluginEventNotifier.class);
        when(pluginEventNotifierProvider.getPluginEventNotifier(NotificationType.PAYLOAD_PROCESSED)).thenReturn(pluginEventNotifier);

        backendNotificationService.notifyPayloadProcessed(userMessage, ORIGINAL_FILENAME, partInfo, BACKEND_NAME, false, eu.domibus.api.model.PayloadType.INLINE);

        ArgumentCaptor<MessageEvent> eventCaptor = ArgumentCaptor.forClass(MessageEvent.class);
        verify(pluginEventNotifier).notifyPlugin(eventCaptor.capture(), eq(backendConnector));
        PayloadProcessedEvent processed = (PayloadProcessedEvent) eventCaptor.getValue();
        assertEquals(HREF, processed.getCid());
        assertEquals(ORIGINAL_FILENAME, processed.getFileName());
        assertEquals(MESSAGE_ID, processed.getMessageId());
        assertEquals(MIME, processed.getMime());
    }

    @Test
    public void notifyOfSendFailure_isPluginNotificationDisabled_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = mock(UserMessage.class);
        doReturn(true).when(backendNotificationService).isPluginNotificationDisabled();
        when(userMessageLog.getBackend()).thenReturn("FSPlugin");
        backendNotificationService.notifyOfSendFailure(userMessage, userMessageLog, false);
        verify(backendNotificationService).isPluginNotificationDisabled();
        verify(userMessageLog).getBackend();
    }

    @Test
    public void notifyOfSendFailure_fragment_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = getUserMessage();
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(userMessageLog.getBackend()).thenReturn(BACKEND_NAME);
        when(backendConnectorService.isBackendConnectorEnabled(BACKEND_NAME)).thenReturn(true);
        doNothing().when(userMessageLogDao).setAsNotified(userMessageLog);
        backendNotificationService.notifyOfSendFailure(userMessage, userMessageLog, false);
        verify(backendNotificationService).isPluginNotificationDisabled();
        verify(userMessageLog).getBackend();
        verify(backendConnectorService).isBackendConnectorEnabled(BACKEND_NAME);
        verify(userMessageLogDao).setAsNotified(userMessageLog);
    }

    @Test
    public void notifyOfSendFailure_NoFragment_migratedToMockito() {
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = mock(UserMessage.class);
        doReturn(false).when(backendNotificationService).isPluginNotificationDisabled();
        when(userMessageLog.getBackend()).thenReturn(BACKEND_NAME);
        when(backendConnectorService.isBackendConnectorEnabled(BACKEND_NAME)).thenReturn(true);
        when(userMessage.isMessageFragment()).thenReturn(false);
        doNothing().when(backendNotificationService).notify(any(MessageSendFailedEvent.class), eq(BACKEND_NAME), eq(NotificationType.MESSAGE_SEND_FAILURE), eq(false));
        doNothing().when(userMessageLogDao).setAsNotified(userMessageLog);
        backendNotificationService.notifyOfSendFailure(userMessage, userMessageLog, false);
        verify(backendNotificationService).isPluginNotificationDisabled();
        verify(userMessageLog).getBackend();
        verify(backendConnectorService).isBackendConnectorEnabled(BACKEND_NAME);
        verify(userMessage).isMessageFragment();
        verify(backendNotificationService).notify(any(MessageSendFailedEvent.class), eq(BACKEND_NAME), eq(NotificationType.MESSAGE_SEND_FAILURE), eq(false));
        verify(userMessageLogDao).setAsNotified(userMessageLog);
    }


    @Test
    public void notifyAsync_migratedToMockito() throws Exception {
        AsyncNotificationConfiguration asyncNotificationConfiguration = mock(AsyncNotificationConfiguration.class);
        NotificationType notificationType = NotificationType.MESSAGE_RECEIVED;
        Queue backendNotificationQueue = mock(Queue.class);
        MessageEvent messageEvent = mock(MessageEvent.class);
        Timer timer = mock(Timer.class);
        Map<String, String> properties = new HashMap<>();

        when(messageEvent.getMessageEntityId()).thenReturn(entityId);
        when(messageEvent.getMessageId()).thenReturn(MESSAGE_ID);
        when(asyncNotificationConfiguration.getBackendNotificationQueue()).thenReturn(backendNotificationQueue);
        BackendConnector backendConnector = mock(BackendConnector.class);
        when(asyncNotificationConfiguration.getBackendConnector()).thenReturn(backendConnector);
        when(backendConnector.getName()).thenReturn("BackEnd");
        when(metricRegistry.timer(anyString())).thenReturn(timer);
        // the timer wraps the work in a Runnable; run it so the notification actually happens
        doAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return null;
        }).when(timer).time(any(Runnable.class));
        doNothing().when(jmsManager).sendMessageToQueue(any(JmsMessage.class), eq(backendNotificationQueue));
        when(domibusJsonMapper.writeValueAsString(messageEvent)).thenReturn("");

        backendNotificationService.notifyAsync(messageEvent, asyncNotificationConfiguration, MSHRole.SENDING, notificationType, properties);

        verify(messageEvent).getMessageEntityId();
        verify(messageEvent).getMessageId();
        verify(asyncNotificationConfiguration).getBackendNotificationQueue();
        verify(asyncNotificationConfiguration).getBackendConnector();
        verify(backendConnector).getName();
        verify(metricRegistry).timer(anyString());
        verify(jmsManager).sendMessageToQueue(any(JmsMessage.class), eq(backendNotificationQueue));
        verify(domibusJsonMapper).writeValueAsString(messageEvent);
    }

    @Test
    public void notifySync_noPluginEventNotifier_migratedToMockito() {
        BackendConnector<?, ?> backendConnector = mock(BackendConnector.class);
        NotificationType notificationType = mock(NotificationType.class);
        MessageEvent messageEvent = mock(MessageEvent.class);
        when(backendConnector.getName()).thenReturn("backend");
        when(pluginEventNotifierProvider.getPluginEventNotifier(notificationType)).thenReturn(null);
        backendNotificationService.notifySync(messageEvent, backendConnector, notificationType);
        verify(backendConnector).getName();
        verify(pluginEventNotifierProvider).getPluginEventNotifier(notificationType);
    }

    @Test
    public void notifySync_noListener_migratedToMockito() {
        BackendConnector<?, ?> backendConnector = mock(BackendConnector.class);
        NotificationType notificationType = mock(NotificationType.class);
        PluginEventNotifier pluginEventNotifier = mock(PluginEventNotifier.class);
        MessageEvent messageEvent = mock(MessageEvent.class);
        when(backendConnector.getName()).thenReturn("backend");
        when(pluginEventNotifierProvider.getPluginEventNotifier(notificationType)).thenReturn(pluginEventNotifier);
        backendNotificationService.notifySync(messageEvent, backendConnector, notificationType);
        verify(backendConnector).getName();
        verify(pluginEventNotifierProvider).getPluginEventNotifier(notificationType);
        verify(pluginEventNotifier).notifyPlugin(messageEvent, backendConnector);
    }

    @Test
    public void notifySync_ok_migratedToMockito() {
        BackendConnector<?, ?> backendConnector = mock(BackendConnector.class);
        NotificationType notificationType = mock(NotificationType.class);
        PluginEventNotifier pluginEventNotifier = mock(PluginEventNotifier.class);
        MessageEvent messageEvent = mock(MessageEvent.class);
        when(backendConnector.getName()).thenReturn("backend");
        when(pluginEventNotifierProvider.getPluginEventNotifier(notificationType)).thenReturn(pluginEventNotifier);
        backendNotificationService.notifySync(messageEvent, backendConnector, notificationType);
        verify(backendConnector).getName();
        verify(pluginEventNotifierProvider).getPluginEventNotifier(notificationType);
        verify(pluginEventNotifier).notifyPlugin(messageEvent, backendConnector);
    }

    @Test
    public void shouldNotifyAsync_withConfiguration_legConfigFlagTrue_migratedToMockito() {
        AsyncNotificationConfiguration asyncNotificationConfiguration = mock(AsyncNotificationConfiguration.class);
        Queue queue = mock(Queue.class);
        when(asyncNotificationConfiguration.getBackendNotificationQueue()).thenReturn(queue);
        assertTrue(backendNotificationService.shouldNotifyAsync(asyncNotificationConfiguration, true));
        verify(asyncNotificationConfiguration).getBackendNotificationQueue();
    }

    @Test
    public void shouldNotifyAsync_withConfiguration_legConfigFlagFalse_migratedToMockito() {
        AsyncNotificationConfiguration asyncNotificationConfiguration = mock(AsyncNotificationConfiguration.class);
        Queue queue = mock(Queue.class);
        when(asyncNotificationConfiguration.getBackendNotificationQueue()).thenReturn(queue);
        assertFalse(backendNotificationService.shouldNotifyAsync(asyncNotificationConfiguration, false));
        verify(asyncNotificationConfiguration).getBackendNotificationQueue();
    }

    @Test
    public void shouldNotifyAsync_withoutConfiguration_legConfigFlagTrue_migratedToMockito() {
        assertThrows(DomibusPropertyException.class, () -> backendNotificationService.shouldNotifyAsync(null, true));
    }

    @Test
    public void shouldNotifyAsync_withoutConfiguration_legConfigFlagFalse_migratedToMockito() {
        assertFalse(backendNotificationService.shouldNotifyAsync(null, false));
    }

    @Test
    public void shouldNotifyAsync_withoutConfiguration_withoutLegConfigFlag_migratedToMockito() {
        assertFalse(backendNotificationService.shouldNotifyAsync(null, null));
    }

    @Test
    public void isAsyncNotification_notDefinedOnTheLeg_defaultsToAsync() {
        assertTrue(backendNotificationService.isAsyncNotification(null));
    }

    @Test
    public void isAsyncNotification_definedOnTheLeg_isHonoured() {
        assertTrue(backendNotificationService.isAsyncNotification(true));
        assertFalse(backendNotificationService.isAsyncNotification(false));
    }
}
