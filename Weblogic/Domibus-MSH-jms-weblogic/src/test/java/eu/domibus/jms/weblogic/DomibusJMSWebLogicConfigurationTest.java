package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.helper.PriorityJmsTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jms.core.JmsTemplate;

import javax.jms.ConnectionFactory;
import javax.jms.JMSContext;
import javax.jms.Session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DomibusJMSWebLogicConfigurationTest {

    DomibusJMSWebLogicConfiguration domibusJMSWebLogicConfiguration;
    @Mock
    ConnectionFactory connectionFactory;

    @BeforeEach
    void setUp() {
        domibusJMSWebLogicConfiguration = new DomibusJMSWebLogicConfiguration();
    }

    @Test
    public void jmsSender() {
        JmsTemplate result = domibusJMSWebLogicConfiguration.jmsSender(connectionFactory);
        // Assert that the template was configured as expected
        assertTrue(result.isSessionTransacted());
        assertEquals(Session.SESSION_TRANSACTED, result.getSessionAcknowledgeMode());
        assertEquals(connectionFactory, result.getConnectionFactory());
    }
}
