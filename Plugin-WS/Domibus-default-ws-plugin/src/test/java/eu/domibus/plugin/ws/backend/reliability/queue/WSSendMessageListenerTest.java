package eu.domibus.plugin.ws.backend.reliability.queue;

import eu.domibus.api.security.AuthUtils;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.AuthenticationExtService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogDao;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.backend.dispatch.WSPluginMessageSender;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.jms.JMSException;
import jakarta.jms.Message;

import static eu.domibus.plugin.ws.backend.WSBackendMessageType.RECEIVE_SUCCESS;
import static eu.domibus.plugin.ws.backend.WSBackendMessageType.SUBMIT_MESSAGE;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class WSSendMessageListenerTest {
    public static final long ID = 1L;
    @InjectMocks
    private WSSendMessageListener wsSendMessageListener;

    @Mock
    private WSPluginMessageSender wsPluginMessageSender;
    @Mock
    private WSBackendMessageLogDao wsBackendMessageLogDao;
    @Mock
    private DomainContextExtService domainContextExtService;
    @Mock
    private AuthenticationExtService authenticationExtService;
    @Mock
    private Message message;

    @Mock
    private WSBackendMessageLogEntity backendMessage;

    @Test
    public void onMessage_JMSException() throws JMSException {
        Mockito.when(message.getStringProperty(MessageConstants.DOMAIN)).thenThrow(new JMSException("ERROR"));
        wsSendMessageListener.doOnMessage(message);
    }

    @Test
    public void onMessage_noMessage() throws JMSException {
        Mockito.when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(MessageConstants.DOMAIN);
        Mockito.when(message.getStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(message.getLongProperty(WSSendMessageListener.ID)).thenReturn(ID);
        Mockito.when(message.getStringProperty(WSSendMessageListener.TYPE)).thenReturn(SUBMIT_MESSAGE.name());
        Mockito.when(wsBackendMessageLogDao.getById(ID)).thenReturn(null);

        wsSendMessageListener.doOnMessage(message);

        Mockito.verify(domainContextExtService).setCurrentDomain(Mockito.argThat(domain ->
                MessageConstants.DOMAIN.equals(domain.getCode()) &&
                        MessageConstants.DOMAIN.equals(domain.getName())
        ));
    }

    @Test
    public void onMessage_wrongId() throws JMSException {
        Mockito.when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(MessageConstants.DOMAIN);
        Mockito.when(message.getStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(message.getLongProperty(WSSendMessageListener.ID)).thenReturn(ID);
        Mockito.when(message.getStringProperty(WSSendMessageListener.TYPE)).thenReturn(SUBMIT_MESSAGE.name());
        Mockito.when(wsBackendMessageLogDao.getById(ID)).thenReturn(backendMessage);
        Mockito.when(backendMessage.getMessageId()).thenReturn("nope");
        Mockito.when(backendMessage.getMessageIds()).thenReturn("nope");
        Mockito.when(backendMessage.getType()).thenReturn(WSBackendMessageType.DELETED_BATCH);

        wsSendMessageListener.doOnMessage(message);

        Mockito.verify(domainContextExtService).setCurrentDomain(Mockito.argThat(domain ->
                MessageConstants.DOMAIN.equals(domain.getCode()) &&
                        MessageConstants.DOMAIN.equals(domain.getName())
        ));
    }

    @Test
    public void onMessage_wrongType() throws JMSException {
        Mockito.when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(MessageConstants.DOMAIN);
        Mockito.when(message.getStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(message.getLongProperty(WSSendMessageListener.ID)).thenReturn(ID);
        Mockito.when(message.getStringProperty(WSSendMessageListener.TYPE)).thenReturn(SUBMIT_MESSAGE.name());
        Mockito.when(wsBackendMessageLogDao.getById(ID)).thenReturn(backendMessage);
        Mockito.when(backendMessage.getMessageId()).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(backendMessage.getType()).thenReturn(RECEIVE_SUCCESS);

        wsSendMessageListener.doOnMessage(message);

        Mockito.verify(domainContextExtService).setCurrentDomain(Mockito.argThat(domain ->
                MessageConstants.DOMAIN.equals(domain.getCode()) &&
                        MessageConstants.DOMAIN.equals(domain.getName())
        ));
    }

    @Test
    public void onMessage_() throws JMSException {
        Mockito.when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(MessageConstants.DOMAIN);
        Mockito.when(message.getStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(message.getLongProperty(WSSendMessageListener.ID)).thenReturn(ID);
        Mockito.when(message.getStringProperty(WSSendMessageListener.TYPE)).thenReturn(SUBMIT_MESSAGE.name());
        Mockito.when(wsBackendMessageLogDao.getById(ID)).thenReturn(backendMessage);
        Mockito.when(backendMessage.getMessageId()).thenReturn(MessageConstants.MESSAGE_ID);
        Mockito.when(backendMessage.getType()).thenReturn(SUBMIT_MESSAGE);

        wsSendMessageListener.doOnMessage(message);

        Mockito.verify(domainContextExtService).setCurrentDomain(Mockito.argThat(domain ->
                MessageConstants.DOMAIN.equals(domain.getCode()) &&
                        MessageConstants.DOMAIN.equals(domain.getName())
        ));
        Mockito.verify(wsPluginMessageSender, Mockito.times(1)).sendNotification(backendMessage);
        Mockito.verify(backendMessage, Mockito.times(1)).setScheduled(false);
    }
}
