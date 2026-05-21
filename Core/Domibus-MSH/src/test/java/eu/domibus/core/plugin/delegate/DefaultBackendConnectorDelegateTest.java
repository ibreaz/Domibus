package eu.domibus.core.plugin.delegate;

import eu.domibus.api.util.ClassUtil;
import eu.domibus.common.MessageDeletedBatchEvent;
import eu.domibus.common.MessageReceiveFailureEvent;
import eu.domibus.core.plugin.BackendConnectorHelper;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DefaultBackendConnectorDelegateTest {

    @Mock
    ClassUtil classUtil;

    @Mock
    protected RoutingService routingService;

    @Mock
    protected BackendConnectorProvider backendConnectorProvider;

    @Mock
    protected BackendConnectorHelper backendConnectorHelper;

    @Mock
    protected AsyncNotificationConfigurationService asyncNotificationConfigurationService;

    @InjectMocks
    DefaultBackendConnectorDelegate defaultBackendConnectorDelegate;

    @Test
    public void testMessageReceive(@Mock final BackendConnector backendConnector,
            @Mock final MessageReceiveFailureEvent event) throws Exception {
        defaultBackendConnectorDelegate.messageReceiveFailed(backendConnector, event);
        verify(backendConnector).messageReceiveFailed(event);
    }

    @Test
    public void messageDeletedBatchEvent(@Mock MessageDeletedBatchEvent event,
            @Mock BackendConnector backendConnector) {
        String backend = "mybackend";
        when(backendConnectorProvider.getBackendConnector(backend)).thenReturn(backendConnector);

        defaultBackendConnectorDelegate.messageDeletedBatchEvent(backend, event);
        verify(backendConnector).messageDeletedBatchEvent(event);
    }
}
