package eu.domibus.core.clustering;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.support.destination.JndiDestinationResolver;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Topic;
import java.util.Optional;

import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ControllerListenerConfigurationTest {

    @InjectMocks
    ControllerListenerConfiguration controllerListenerConfiguration;

    @Test
    public void createDefaultMessageListenerContainer(@Mock ConnectionFactory connectionFactory,
            @Mock Topic destination,
            @Mock ControllerListenerService messageListener,
            @Mock Optional<JndiDestinationResolver> internalDestinationResolver,
            @Mock DomibusPropertyProvider domibusPropertyProvider) {

        when(domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_INTERNAL_COMMAND_CONCURENCY)).thenReturn("2-3");

        DefaultMessageListenerContainer defaultMessageListenerContainer = controllerListenerConfiguration.createDefaultMessageListenerContainer(connectionFactory, destination, messageListener, internalDestinationResolver, domibusPropertyProvider);
        Assertions.assertEquals(2, defaultMessageListenerContainer.getConcurrentConsumers());
        Assertions.assertEquals(3, defaultMessageListenerContainer.getMaxConcurrentConsumers());
        Assertions.assertEquals(destination, defaultMessageListenerContainer.getDestination());

    }
}
