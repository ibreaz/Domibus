package eu.domibus.core.jms;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jms.config.DefaultJmsListenerContainerFactory;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.destination.JndiDestinationResolver;
import org.springframework.scheduling.SchedulingTaskExecutor;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Session;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class InternalJmsListenerContainerFactoryConfigurationTest {

    @InjectMocks
    InternalJmsListenerContainerFactoryConfiguration internalJmsListenerContainerFactoryConfiguration;

    @Mock
    DefaultJmsListenerContainerFactory defaultJmsListenerContainerFactory;

    @Test
    @Disabled("EDELIVERY-16641")
    public void internalJmsListenerContainerFactory(@Mock ConnectionFactory connectionFactory,
            @Mock DomibusPropertyProvider domibusPropertyProvider,
            @Mock MappingJackson2MessageConverter jackson2MessageConverter,
            @Mock Optional<JndiDestinationResolver> internalDestinationResolver,
            @Mock SchedulingTaskExecutor schedulingTaskExecutor)

    {

        String concurrency = "2-3";

        when(domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_INTERNAL_QUEUE_CONCURENCY)).thenReturn(concurrency);


        internalJmsListenerContainerFactoryConfiguration.internalJmsListenerContainerFactory(connectionFactory, domibusPropertyProvider, jackson2MessageConverter, internalDestinationResolver, schedulingTaskExecutor);
        MessageConverter messageConverter = null;
        Assertions.assertEquals(messageConverter, jackson2MessageConverter);

        ConnectionFactory cf = null;
        Assertions.assertEquals(connectionFactory, cf);

        String factoryConcurrency = null;
        Assertions.assertEquals(factoryConcurrency, concurrency);

        Integer sessionAckMode = null;
        Assertions.assertEquals(Session.SESSION_TRANSACTED, sessionAckMode.intValue());
        verify(defaultJmsListenerContainerFactory).setMessageConverter(messageConverter = any());
        verify(defaultJmsListenerContainerFactory).setConnectionFactory(cf = any());
        verify(defaultJmsListenerContainerFactory).setConcurrency(factoryConcurrency = any());

        verify(defaultJmsListenerContainerFactory).setSessionTransacted(true);
        verify(defaultJmsListenerContainerFactory).setSessionAcknowledgeMode(sessionAckMode = any());

        verify(defaultJmsListenerContainerFactory).setTaskExecutor(schedulingTaskExecutor);
    }
}
