package eu.domibus.jms.spi.helper;

import eu.domibus.jms.spi.InternalJmsMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Message;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertSame;

@ExtendWith(MockitoExtension.class)
public class JMSMessageCreatorTest {

    @InjectMocks
    JmsMessageCreator jmsMessageCreator;

    @Mock
    Session session;

    @Mock
    Message message;

    @Mock
    TextMessage textMessage;

    @Mock
    InternalJmsMessage internalJmsMessage;

    @BeforeEach
    void setUp() {
        // No-op, fields are injected by Mockito
    }

    @Test
    public void testCreateMessage() throws JMSException {
        int priority = 5;
        // Mock doCreateMessage to return our message
        JmsMessageCreator spyCreator = spy(jmsMessageCreator);
        doReturn(message).when(spyCreator).doCreateMessage(session);
        when(internalJmsMessage.getPriority()).thenReturn(priority);
        // Call method under test
        spyCreator.createMessage(session);
        // Verify interactions
        verify(message).setJMSPriority(priority);
        verify(message).setStringProperty(InternalJmsMessage.MESSAGE_PRIORITY_USED, "true");
    }

    @Test
    public void testCreateTextMessage() throws Exception {
        Map<String, String> properties = new HashMap<>();
        properties.put("key1", "value1");
        JmsMessageCreator spyCreator = spy(jmsMessageCreator);
        when(session.createTextMessage()).thenReturn(textMessage);
        when(internalJmsMessage.getContent()).thenReturn("mycontent");
        when(internalJmsMessage.getType()).thenReturn("mytype");
        when(internalJmsMessage.getCustomProperties()).thenReturn(properties);
        // Call method under test
        spyCreator.createTextMessage(session);
        // Verify interactions
        verify(textMessage).setText("mycontent");
        verify(textMessage).setJMSType("mytype");
        verify(textMessage).setStringProperty("key1", "value1");
    }

    @Test
    public void testCreateMapMessageWithHeadersAndProperties() throws JMSException {
        InternalJmsMessage snapshotMessage = new InternalJmsMessage();
        snapshotMessage.setMessageType(InternalJmsMessage.MessageType.MAP_MESSAGE);
        snapshotMessage.setType("MESSAGE_SEND_SUCCESS");
        snapshotMessage.setJmsCorrelationId("correlation");
        snapshotMessage.setPriority(7);
        snapshotMessage.setProperty("BODY", "notification");
        snapshotMessage.setProperty("DOMAIN", "default");
        MapMessage mapMessage = mock(MapMessage.class);
        when(session.createMapMessage()).thenReturn(mapMessage);

        assertSame(mapMessage, new JmsMessageCreator(snapshotMessage).createMessage(session));

        verify(session, never()).createTextMessage();
        verify(mapMessage).setJMSType("MESSAGE_SEND_SUCCESS");
        verify(mapMessage).setJMSCorrelationID("correlation");
        verify(mapMessage).setJMSPriority(7);
        verify(mapMessage).setStringProperty("BODY", "notification");
        verify(mapMessage).setStringProperty("DOMAIN", "default");
    }
}
