package eu.domibus.plugin.ws.backend.reliability.retry;

import eu.domibus.ext.domain.JmsMessageDTO;
import eu.domibus.ext.services.JMSExtService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogDao;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.backend.reliability.queue.WSSendMessageListener;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRule;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.jms.JMSException;
import jakarta.jms.Queue;
import java.util.*;

import static eu.domibus.common.MessageStatus.ACKNOWLEDGED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginBackendScheduleRetryServiceTest {
    public static final String FINAL_RECIPIENT = "finalRecipient";
    public static final String ORIGINAL_SENDER = "originalSender";
    public static final String MESSAGE_ID = "messageId";
    public static final long MESSAGE_ENTITY_ID = 555;
    public static final int RETRY_MAX = 10;
    public static final String RULE_NAME = "ruleName";
    public static final long BACKEND_MESSAGE_ID = 1L;
    public static final long BACKEND_MESSAGE_ID2 = 2L;
    public static final String MESSAGE_ID_2 = "messageId2";

    @Spy
    @InjectMocks
    WSPluginBackendScheduleRetryService retryService;

    @Mock
    private WSBackendMessageLogDao wsBackendMessageLogDao;

    @Mock
    protected JMSExtService jmsExtService;

    @Mock
    protected Queue wsPluginSendQueue;


    @Test
    public void getMessagesNotAlreadyScheduled() {
        List<WSBackendMessageLogEntity> wsBackendMessageLogEntities = Collections.singletonList(new WSBackendMessageLogEntity());
        when(wsBackendMessageLogDao.findRetryMessages()).thenReturn(wsBackendMessageLogEntities);
        List<WSBackendMessageLogEntity> messagesNotAlreadyScheduled = retryService.getMessagesNotAlreadyScheduled();
        assertEquals(1, messagesNotAlreadyScheduled.size());
        assertNotNull(messagesNotAlreadyScheduled.get(0));
        verify(wsBackendMessageLogDao).findRetryMessages();
    }

    @Test
    public void getMessagesNotAlreadyScheduled_empty() {
        when(wsBackendMessageLogDao.findRetryMessages()).thenReturn(new ArrayList<>());
        assertEquals(0, retryService.getMessagesNotAlreadyScheduled().size());
        verify(wsBackendMessageLogDao).findRetryMessages();
    }

    @Test
    public void sendNotification(@Mock WSPluginDispatchRule rule) {

        when(rule.getRuleName()).thenReturn(RULE_NAME);

        when(rule.getRetryCount()).thenReturn(RETRY_MAX);

        HashMap<String, String> props = new HashMap<>();
        props.put(FINAL_RECIPIENT, FINAL_RECIPIENT);
        props.put(ORIGINAL_SENDER, ORIGINAL_SENDER);
        props.put(MessageConstants.STATUS_TO, ACKNOWLEDGED.name());
        retryService.schedule(MESSAGE_ID, MESSAGE_ENTITY_ID, props, rule, WSBackendMessageType.SEND_SUCCESS);

        ArgumentCaptor<WSBackendMessageLogEntity> entityCaptor = ArgumentCaptor.forClass(WSBackendMessageLogEntity.class);
        verify(wsBackendMessageLogDao).create(entityCaptor.capture());
        WSBackendMessageLogEntity wsBackendMessageLogEntity = entityCaptor.getValue();

        assertEquals(MESSAGE_ID, wsBackendMessageLogEntity.getMessageId());
        assertEquals(RULE_NAME, wsBackendMessageLogEntity.getRuleName());
        assertEquals(ACKNOWLEDGED, wsBackendMessageLogEntity.getMessageStatus());
        assertEquals(FINAL_RECIPIENT, wsBackendMessageLogEntity.getFinalRecipient());
        assertEquals(ORIGINAL_SENDER, wsBackendMessageLogEntity.getOriginalSender());
        assertEquals(WSBackendMessageType.SEND_SUCCESS, wsBackendMessageLogEntity.getType());
        assertEquals(0, wsBackendMessageLogEntity.getSendAttempts());
        assertEquals(RETRY_MAX, wsBackendMessageLogEntity.getSendAttemptsMax());
        assertTrue(wsBackendMessageLogEntity.getScheduled());

        ArgumentCaptor<JmsMessageDTO> jmsCaptor = ArgumentCaptor.forClass(JmsMessageDTO.class);
        verify(jmsExtService).sendMessageToQueue(jmsCaptor.capture(), eq(wsPluginSendQueue));
        JmsMessageDTO jmsMessageDTO = jmsCaptor.getValue();
        assertEquals(MESSAGE_ID, jmsMessageDTO.getProperties().get(MessageConstants.MESSAGE_ID));
        assertEquals(0L, jmsMessageDTO.getProperties().get(WSSendMessageListener.ID));
        assertEquals(WSBackendMessageType.SEND_SUCCESS.name(), jmsMessageDTO.getProperties().get(WSSendMessageListener.TYPE));
        verify(rule).getRetryCount();
    }

    @Test
    public void sendNotifications(@Mock WSBackendMessageLogEntity entity1, @Mock WSBackendMessageLogEntity entity2) throws JMSException {
        List<WSBackendMessageLogEntity> entities = Arrays.asList(entity1, entity2);
        doReturn(entities).when(retryService).getMessagesNotAlreadyScheduled();
        when(entity1.getMessageId()).thenReturn(MESSAGE_ID);
        when(entity1.getEntityId()).thenReturn(BACKEND_MESSAGE_ID);
        when(entity1.getType()).thenReturn(WSBackendMessageType.SEND_SUCCESS);
        when(entity2.getMessageId()).thenReturn(MESSAGE_ID_2);
        when(entity2.getEntityId()).thenReturn(BACKEND_MESSAGE_ID2);
        when(entity2.getType()).thenReturn(WSBackendMessageType.SEND_FAILURE);
        when(wsPluginSendQueue.getQueueName()).thenReturn("queueName");

        retryService.scheduleWaitingForRetry(() -> false);

        ArgumentCaptor<JmsMessageDTO> jmsCaptor = ArgumentCaptor.forClass(JmsMessageDTO.class);
        verify(jmsExtService, times(2)).sendMessageToQueue(jmsCaptor.capture(), eq(wsPluginSendQueue));
        List<JmsMessageDTO> jmsMessageDTO = jmsCaptor.getAllValues();

        assertEquals(MESSAGE_ID, jmsMessageDTO.get(0).getProperties().get(MessageConstants.MESSAGE_ID));
        assertEquals(BACKEND_MESSAGE_ID, jmsMessageDTO.get(0).getProperties().get(WSSendMessageListener.ID));
        assertEquals(WSBackendMessageType.SEND_SUCCESS.name(), jmsMessageDTO.get(0).getProperties().get(WSSendMessageListener.TYPE));

        assertEquals(MESSAGE_ID_2, jmsMessageDTO.get(1).getProperties().get(MessageConstants.MESSAGE_ID));
        assertEquals(BACKEND_MESSAGE_ID2, jmsMessageDTO.get(1).getProperties().get(WSSendMessageListener.ID));
        assertEquals(WSBackendMessageType.SEND_FAILURE.name(), jmsMessageDTO.get(1).getProperties().get(WSSendMessageListener.TYPE));


        verify(entity1).setScheduled(true);
        verify(entity2).setScheduled(true);
        verify(retryService).getMessagesNotAlreadyScheduled();
    }

    @Test
    public void send(@Mock WSPluginDispatchRule rule,
            @Mock WSBackendMessageLogEntity backendMessage) {

        doReturn(backendMessage).when(retryService).createWsBackendMessageLogEntity(anyList(), eq(WSBackendMessageType.DELETED_BATCH), eq(FINAL_RECIPIENT), eq(rule));

        when(backendMessage.getEntityId()).thenReturn(1L);
        when(backendMessage.getType()).thenReturn(WSBackendMessageType.DELETED_BATCH);
        when(backendMessage.getMessageId()).thenReturn(MESSAGE_ID);

        retryService.schedule(Arrays.asList("1", "2"), FINAL_RECIPIENT, rule, WSBackendMessageType.DELETED_BATCH);
        verify(wsBackendMessageLogDao).create(backendMessage);

        verify(retryService).scheduleBackendMessage(backendMessage);
    }
}
