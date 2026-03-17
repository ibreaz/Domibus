package eu.domibus.core.jms;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.jms.spi.InternalJmsMessage;
import mockit.Expectations;
import mockit.Tested;
import mockit.Verifications;
import mockit.integration.junit5.JMockitExtension;
import org.apache.activemq.command.ActiveMQTextMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@ExtendWith(JMockitExtension.class)
class JMSMessageMapperTest {

    @Tested
    JMSMessageMapper jmsMessageMapper;

    @Test
    void testConvertJMSMessageSPIList() {
        List<InternalJmsMessage> messagesSPIList = new ArrayList<>();
        final InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        final BrokerMessage jmsMessage = new BrokerMessage();
        messagesSPIList.add(internalJmsMessage);

        new Expectations(jmsMessageMapper) {{
            jmsMessageMapper.convert(internalJmsMessage);
            result = jmsMessage;
        }};

        List<BrokerMessage> convert = jmsMessageMapper.convert(messagesSPIList);
        assertEquals(convert.size(), 1);

        new Verifications() {{
            // Verifies an expected invocation:
            jmsMessageMapper.convert(internalJmsMessage);
            times = 1;
        }};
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

        BrokerMessage convert = jmsMessageMapper.convert(internalJmsMessage);
        assertEquals("myType", convert.getType());
        assertEquals("myid", convert.getId());
        assertEquals("mycontent", convert.getContent());
        assertEquals(date, convert.getTimestamp());
        assertEquals(1, convert.getProperties().size());
        assertEquals("myvalue", convert.getProperties().get("mykey"));
    }

    @Test
    void testConvertJmsMessage() {
        BrokerMessage jmsMessage = new BrokerMessage();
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

    @Test
    void testConvertJmsApiMessage() throws Exception {
        ActiveMQTextMessage message = new ActiveMQTextMessage();
        message.setJMSMessageID("myid");
        message.setJMSCorrelationID("corr-id");
        message.setJMSType("myType");
        message.setJMSPriority(7);
        message.setJMSTimestamp(1710000000000L);
        message.setText("mycontent");
        message.setStringProperty("mykey", "myvalue");

        BrokerMessage convert = jmsMessageMapper.convert(message);
        assertEquals("myType", convert.getType());
        assertEquals(message.getJMSMessageID(), convert.getId());
        assertEquals("corr-id", convert.getCorrelationId());
        assertEquals("mycontent", convert.getContent());
        assertEquals(1710000000000L, convert.getTimestamp().getTime());
        assertEquals(7, convert.getPriority());
        assertEquals("myvalue", convert.getProperties().get("mykey"));
    }

}
