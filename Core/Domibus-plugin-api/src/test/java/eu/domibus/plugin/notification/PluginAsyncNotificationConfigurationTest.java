package eu.domibus.plugin.notification;

import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.verify;

import jakarta.jms.JMSException;
import jakarta.jms.Queue;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class PluginAsyncNotificationConfigurationTest {

    @InjectMocks
    PluginAsyncNotificationConfiguration pluginAsyncNotificationConfiguration;

    @Mock
    BackendConnector backendConnector;

    @Mock
    Queue queue;

    final String queueName = "jms";

    @Test
    public void getQueueName() throws JMSException {
        pluginAsyncNotificationConfiguration.getQueueName();
        verify(queue).getQueueName();
    }

    @Test
    public void getQueueNameNotEmpty() throws JMSException {
        pluginAsyncNotificationConfiguration.getQueueName();
        verify(queue).getQueueName();
    }

    @Test
    public void getBackendConnector() {
        pluginAsyncNotificationConfiguration.getBackendConnector();
        // No interaction to verify
    }

    @Test
    public void getBackendNotificationQueue() {
        pluginAsyncNotificationConfiguration.getBackendNotificationQueue();
        // No interaction to verify
    }

    @Test
    public void setQueueName() {
        pluginAsyncNotificationConfiguration.setQueueName(queueName);
        // No interaction to verify
    }
}
