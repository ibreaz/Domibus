package eu.domibus.core.jms;

import eu.domibus.api.jms.JmsMessage;
import eu.domibus.jms.spi.InternalJmsMessage;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class JMSMessageMapperTest {

    @InjectMocks
    JMSMessageMapper jmsMessageMapper;

    @Test
    @Disabled("EDELIVERY-16641")
    void testConvertJMSMessageSPIList() {
        List<InternalJmsMessage> messagesSPIList = new ArrayList<>();
        final InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        final JmsMessage jmsMessage = new JmsMessage();
        messagesSPIList.add(internalJmsMessage);
        when(jmsMessageMapper.convert(internalJmsMessage)).thenReturn(jmsMessage);

        List<JmsMessage> convert = jmsMessageMapper.convert(messagesSPIList);
        assertEquals(convert.size(), 1);
        // Verifies an expected invocation:
        verify(jmsMessageMapper).convert(internalJmsMessage);
    }

    @Test
    void testConvertJmsMessageSPI() {
        InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        internalJmsMessage.setType("myType");
        internalJmsMessage.setId("myid");
        internalJmsMessage.setContent("mycontent");
        Date date = new Date();
        internalJmsMessage.setTimestamp(date);
        Map<String, String> messageProperties = new HashMap<>();
        messageProperties.put("mykey", "myvalue");
        internalJmsMessage.setProperties(messageProperties);

        JmsMessage convert = jmsMessageMapper.convert(internalJmsMessage);
        assertEquals("myType", convert.getType());
        assertEquals("myid", convert.getId());
        assertEquals("mycontent", convert.getContent());
        assertEquals(date, convert.getTimestamp());
        assertEquals(1, convert.getProperties().size());
        assertEquals("myvalue", convert.getProperties().get("mykey"));
    }

    @Test
    void testConvertJmsMessage() {
        JmsMessage jmsMessage = new JmsMessage();
        jmsMessage.setType("myType");
        jmsMessage.setId("myid");
        jmsMessage.setContent("mycontent");
        Date date = new Date();
        jmsMessage.setTimestamp(date);
        Map<String, String> messageProperties = new HashMap<>();
        messageProperties.put("mykey", "myvalue");
        jmsMessage.setProperties(messageProperties);

        InternalJmsMessage convert = jmsMessageMapper.convert(jmsMessage);
        assertEquals("myType", convert.getType());
        assertEquals("myid", convert.getId());
        assertEquals("mycontent", convert.getContent());
        assertEquals(date, convert.getTimestamp());
        assertEquals(1, convert.getProperties().size());
        assertEquals("myvalue", convert.getProperties().get("mykey"));
    }

}
