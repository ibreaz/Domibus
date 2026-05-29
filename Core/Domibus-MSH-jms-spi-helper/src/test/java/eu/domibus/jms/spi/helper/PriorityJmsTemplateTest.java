package eu.domibus.jms.spi.helper;

import eu.domibus.jms.spi.InternalJmsMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageProducer;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PriorityJmsTemplateTest {

    PriorityJmsTemplate priorityJmsTemplate;

    @Mock
    MessageProducer producer;
    @Mock
    Message message;

    @BeforeEach
    void setUp() {
        priorityJmsTemplate = new PriorityJmsTemplate();
    }

    @Test
    public void doSendWithDefaultPriority() throws JMSException {
        Integer defaultPriority = 4;
        Long timeToLive = 23L;
        PriorityJmsTemplate spyTemplate = spy(priorityJmsTemplate);
        doReturn(defaultPriority).when(spyTemplate).getPriority();
        doReturn(DeliveryMode.PERSISTENT).when(spyTemplate).getDeliveryMode();
        doReturn(timeToLive).when(spyTemplate).getTimeToLive();
        spyTemplate.doSend(producer, message);
        verify(producer).send(message, DeliveryMode.PERSISTENT, defaultPriority, timeToLive);
    }

    @Test
    public void doSendWithMessagePriority() throws JMSException {
        Integer defaultPriority = 4;
        Integer messagePriority = 5;
        Long timeToLive = 23L;
        PriorityJmsTemplate spyTemplate = spy(priorityJmsTemplate);
        doReturn(defaultPriority).when(spyTemplate).getPriority();
        when(message.getStringProperty(InternalJmsMessage.MESSAGE_PRIORITY_USED)).thenReturn("true");
        when(message.getJMSPriority()).thenReturn(messagePriority);
        doReturn(DeliveryMode.PERSISTENT).when(spyTemplate).getDeliveryMode();
        doReturn(timeToLive).when(spyTemplate).getTimeToLive();
        spyTemplate.doSend(producer, message);
        verify(producer).send(message, DeliveryMode.PERSISTENT, messagePriority, timeToLive);
    }
}
