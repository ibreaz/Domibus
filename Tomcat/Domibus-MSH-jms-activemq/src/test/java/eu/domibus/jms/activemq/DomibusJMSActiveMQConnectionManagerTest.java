package eu.domibus.jms.activemq;

import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusJMSActiveMQConnectionManagerTest {

    @Test
    void returnsPromotedBrokerInSameRequestAfterRefreshingOfflineProxies() {
        DomibusJMSActiveMQBroker broker = mock(DomibusJMSActiveMQBroker.class);
        when(broker.isOnline()).thenReturn(false, true);
        when(broker.isMaster()).thenReturn(true);
        assertSame(broker, manager(broker).getMasterDomibusActiveMQBroker());
        verify(broker).refresh();
    }

    @Test
    void reportsUnavailableMasterAfterOneBoundedRetry() {
        DomibusJMSActiveMQBroker broker = mock(DomibusJMSActiveMQBroker.class);
        when(broker.isOnline()).thenReturn(true);
        when(broker.isMaster()).thenThrow(new IllegalStateException("unreachable"));
        assertThrows(DomibusJMSException.class, () -> manager(broker).getMasterDomibusActiveMQBroker());
        verify(broker).refresh();
        verify(broker, times(2)).setOffline();
    }

    @Test
    void healthyMasterDoesNotRefresh() {
        DomibusJMSActiveMQBroker broker = mock(DomibusJMSActiveMQBroker.class);
        when(broker.isOnline()).thenReturn(true);
        when(broker.isMaster()).thenReturn(true);
        assertSame(broker, manager(broker).getMasterDomibusActiveMQBroker());
        verify(broker, never()).refresh();
    }

    @SuppressWarnings("unchecked")
    private DomibusJMSActiveMQConnectionManager manager(DomibusJMSActiveMQBroker broker) {
        DomibusPropertyProvider properties = mock(DomibusPropertyProvider.class);
        when(properties.getCommaSeparatedPropertyValues(ACTIVE_MQ_BROKER_NAME)).thenReturn(List.of("node1"));
        when(properties.getCommaSeparatedPropertyValues(ACTIVE_MQ_JMXURL)).thenReturn(List.of("service:jmx:rmi:///jndi/rmi://node1:1199/jmxrmi"));
        ObjectProvider<DomibusJMSActiveMQBroker> brokers = mock(ObjectProvider.class);
        when(brokers.getObject(any(Object[].class))).thenReturn(broker);
        DomibusJMSActiveMQConnectionManager manager = new DomibusJMSActiveMQConnectionManager(properties, null, null, brokers);
        manager.init();
        return manager;
    }
}
