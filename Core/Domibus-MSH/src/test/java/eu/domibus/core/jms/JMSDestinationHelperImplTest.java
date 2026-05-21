package eu.domibus.core.jms;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.RegexUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JMSDestinationHelperImplTest {

    @Mock
    RegexUtil regexUtil;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    JMSDestinationHelperImpl jmsDestinationHelper;

    @Test
    public void testIsInternalWithNoInternalExpressionDefined() {
        String queueName = "myQueue";
        when(domibusPropertyProvider.getProperty(anyString())).thenReturn(null);

        boolean internal = jmsDestinationHelper.isInternal(queueName);
        Assertions.assertFalse(internal);
    }

    @Test
    public void testIsInternal() {
        final String queueName = "myQueue";
        when(domibusPropertyProvider.getProperty(anyString())).thenReturn("myexpression");
        when(regexUtil.matches("myexpression", queueName)).thenReturn(true);

        boolean internal = jmsDestinationHelper.isInternal(queueName);
        Assertions.assertTrue(internal);

    }

    @Test
    public void testWildflyQueueNameIsInternal() {
        final String queueName = "jms.queue.DomibusAlertMessageQueue";
        final String internalQueueExpression = ".*jms.queue.(Domibus[a-zA-Z]|DLQ|ExpiryQueue|internal|backend.jms|notification.jms|notification.webservice|notification.sutController|notification.filesystem).*";
        when(domibusPropertyProvider.getProperty(anyString())).thenReturn(internalQueueExpression);
        when(regexUtil.matches(internalQueueExpression, queueName)).thenReturn(true);

        boolean internal = jmsDestinationHelper.isInternal(queueName);
        Assertions.assertTrue(internal);
    }

    @Test
    public void testWeblogicQueueNameIsInternal() {
        final String queueName = "domibus.backend.jms.inQueue ";
        final String internalQueueExpression = ".*domibus.(internal|DLQ|backend|.jms|notification|.jms|notification|.webservice|notification|.sutController|notification|.filesystem).*";
        when(domibusPropertyProvider.getProperty(anyString())).thenReturn(internalQueueExpression);
        when(regexUtil.matches(internalQueueExpression, queueName)).thenReturn(true);

        boolean internal = jmsDestinationHelper.isInternal(queueName);
        Assertions.assertTrue(internal);
    }

    @Test
    public void testTomcatQueueNameIsInternal() {
        final String queueName = "domibus.backend.jms.outQueue";
        final String internalQueueExpression = ".*domibus.(internal|DLQ|backend|.jms|notification|.jms|notification|.webservice|notification|.sutController|notification|.filesystem).*";
        when(domibusPropertyProvider.getProperty(anyString())).thenReturn(internalQueueExpression);
        when(regexUtil.matches(internalQueueExpression, queueName)).thenReturn(true);

        boolean internal = jmsDestinationHelper.isInternal(queueName);
        Assertions.assertTrue(internal);
    }
}
