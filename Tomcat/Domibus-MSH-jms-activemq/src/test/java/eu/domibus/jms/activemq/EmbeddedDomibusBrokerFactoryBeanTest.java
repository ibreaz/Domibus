package eu.domibus.jms.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.Destination;
import org.apache.activemq.command.ActiveMQDestination;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import static eu.domibus.jms.spi.InternalJMSConstants.PROP_MAX_BROWSE_SIZE;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EmbeddedDomibusBrokerFactoryBeanTest {

    @Test
    void asyncStandbyDoesNotTouchDestinations() throws Exception {
        BrokerService broker = mock(BrokerService.class);
        when(broker.isStartAsync()).thenReturn(true);
        EmbeddedDomibusBrokerFactoryBean factory = factory(broker);
        assertSame(broker, factory.getObject());
        verify(broker, never()).getDestinations();
        verify(broker, never()).getDestination(any());
        verifyNoInteractions(factory.domibusPropertyProvider);
    }

    @Test
    void synchronousCustomXmlRetainsLegacyBrowseLimit() throws Exception {
        BrokerService broker = mock(BrokerService.class);
        ActiveMQDestination queue = new ActiveMQQueue("domibus.test");
        Destination destination = mock(Destination.class);
        when(broker.getDestinations()).thenReturn(new ActiveMQDestination[]{queue});
        when(broker.getDestination(queue)).thenReturn(destination);
        EmbeddedDomibusBrokerFactoryBean factory = factory(broker);
        when(factory.domibusPropertyProvider.getProperty(PROP_MAX_BROWSE_SIZE)).thenReturn("1234");
        assertSame(broker, factory.getObject());
        verify(destination).setMaxBrowsePageSize(1234);
    }

    private EmbeddedDomibusBrokerFactoryBean factory(BrokerService broker) {
        EmbeddedDomibusBrokerFactoryBean factory = new EmbeddedDomibusBrokerFactoryBean(new ByteArrayResource(new byte[0])) {
            @Override
            public BrokerService getBroker() {
                return broker;
            }
        };
        factory.domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        return factory;
    }
}
