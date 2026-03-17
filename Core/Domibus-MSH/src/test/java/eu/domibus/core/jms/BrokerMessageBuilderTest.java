package eu.domibus.core.jms;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.jms.BrokerMessageBuilder;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(JMockitExtension.class)
class BrokerMessageBuilderTest {

    @Test
    void testCreateMessage() {
        BrokerMessage message = BrokerMessageBuilder
                .create()
                .property("stringProp", "myString")
                .property("integerProp", "100")
                .property("longProp", "200")
                .correlationId("corr-id")
                .build();

        assertEquals("myString", message.getProperty("stringProp"));
        assertEquals(100, Integer.parseInt(message.getProperty("integerProp")));
        assertEquals(200L, Long.parseLong(message.getProperty("longProp")));
        assertEquals("corr-id", message.getCorrelationId());
    }
}
