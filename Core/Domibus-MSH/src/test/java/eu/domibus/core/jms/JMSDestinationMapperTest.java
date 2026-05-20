package eu.domibus.core.jms;

import eu.domibus.api.jms.JMSDestination;
import eu.domibus.core.jms.JMSDestinationMapper;
import eu.domibus.jms.spi.InternalJMSDestination;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JMSDestinationMapperTest {

    @InjectMocks
    JMSDestinationMapper destinationMapper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testConvertJMSDestinationMap() throws Exception {
        Map<String, InternalJMSDestination> destinations = new HashMap<>();
        final InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        final JMSDestination jmsDestination = new JMSDestination();
        destinations.put("destinationkey", internalJmsDestination);
        when(destinationMapper.convert(internalJmsDestination)).thenReturn(jmsDestination);

        Map<String, JMSDestination> convert = destinationMapper.convert(destinations);
        assertEquals(convert.size(), 1);
        // Verifies an expected invocation:
        verify(destinationMapper).convert(internalJmsDestination);
    }

    @Test
    public void testConvertJMSDestination() throws Exception {
        InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        internalJmsDestination.setType("myType");
        internalJmsDestination.setName("myName");
        internalJmsDestination.setNumberOfMessages(2);
        internalJmsDestination.setInternal(true);
        Map<String, Object> messageProperties = new HashMap<>();
        messageProperties.put("mykey", "myvalue");
        internalJmsDestination.setProperties(messageProperties);

        JMSDestination convert = destinationMapper.convert(internalJmsDestination);
        assertEquals(convert.getType(), "myType");
        assertEquals(convert.getName(), "myName");
        assertEquals(convert.getNumberOfMessages(), 2);
        assertEquals(convert.isInternal(), true);
        assertEquals(convert.getProperties().size(), 1);
        assertEquals(convert.getProperties().get("mykey"), "myvalue");
    }

}
