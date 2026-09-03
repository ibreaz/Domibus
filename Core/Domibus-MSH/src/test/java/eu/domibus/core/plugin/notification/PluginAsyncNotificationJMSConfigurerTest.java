package eu.domibus.core.plugin.notification;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.notification.AsyncNotificationConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jms.config.JmsListenerContainerFactory;
import org.springframework.jms.config.JmsListenerEndpointRegistrar;
import org.springframework.jms.config.SimpleJmsListenerEndpoint;

import jakarta.jms.JMSException;
import jakarta.jms.Queue;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginAsyncNotificationJMSConfigurerTest {

    PluginAsyncNotificationJMSConfigurer pluginAsyncNotificationJMSConfigurer;

    @Mock
    ObjectProvider<PluginAsyncNotificationListener> asyncNotificationListenerProvider;

    @Mock
    protected JmsListenerContainerFactory internalJmsListenerContainerFactory;


    @BeforeEach
    void setUp() {
        pluginAsyncNotificationJMSConfigurer = new PluginAsyncNotificationJMSConfigurer(internalJmsListenerContainerFactory, asyncNotificationListenerProvider, null);
    }

    @Test
    public void configureJmsListenersWithNoAsyncPlugins(@Mock JmsListenerEndpointRegistrar registrar) {
        pluginAsyncNotificationJMSConfigurer.asyncNotificationConfigurations = null;

        PluginAsyncNotificationJMSConfigurer spyConfigurer = spy(pluginAsyncNotificationJMSConfigurer);

        spyConfigurer.configureJmsListeners(registrar);
        verify(spyConfigurer, never()).initializeAsyncNotificationLister(eq(registrar), any(AsyncNotificationConfiguration.class));
    }

    @Test
    public void initializeAsyncNotificationLister(@Mock JmsListenerEndpointRegistrar registrar,
            @Mock AsyncNotificationConfiguration asyncNotificationConfiguration,
            @Mock BackendConnector backendConnector,
            @Mock Queue queue,
            @Mock SimpleJmsListenerEndpoint endpoint) {

        when(asyncNotificationConfiguration.getBackendConnector()).thenReturn(backendConnector);

        when(asyncNotificationConfiguration.getBackendNotificationQueue()).thenReturn(queue);

        PluginAsyncNotificationJMSConfigurer spyConfigurer = spy(pluginAsyncNotificationJMSConfigurer);
        doReturn(endpoint).when(spyConfigurer).createJMSListener(asyncNotificationConfiguration);

        spyConfigurer.initializeAsyncNotificationLister(registrar, asyncNotificationConfiguration);
        verify(registrar).registerEndpoint(endpoint, internalJmsListenerContainerFactory);
    }

    @Test
    public void createJMSListener(@Mock AsyncNotificationConfiguration asyncNotificationListener,
            @Mock BackendConnector backendConnector,
            @Mock PluginAsyncNotificationListener pluginAsyncNotificationListener) throws JMSException {
        String queueName = "myqueue";
        when(asyncNotificationListener.getBackendConnector()).thenReturn(backendConnector);
        when(asyncNotificationListener.getBackendNotificationQueue()).thenReturn(mock(Queue.class));
        when(asyncNotificationListenerProvider.getObject(asyncNotificationListener)).thenReturn(pluginAsyncNotificationListener);
        when(asyncNotificationListener.getQueueName()).thenReturn(queueName);

        SimpleJmsListenerEndpoint jmsListener = pluginAsyncNotificationJMSConfigurer.createJMSListener(asyncNotificationListener);
        Assertions.assertEquals(jmsListener.getMessageListener(), pluginAsyncNotificationListener);
        Assertions.assertEquals(jmsListener.getDestination(), queueName);
    }
}
