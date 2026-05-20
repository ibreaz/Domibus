package eu.domibus.core.plugin.notification;

import eu.domibus.common.DeliverMessageEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.core.plugin.delegate.BackendConnectorDelegate;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginMessageReceivedNotifierTest {

    @InjectMocks
    PluginMessageReceivedNotifier pluginMessageReceivedNotifier;

    @Mock
    protected BackendConnectorDelegate backendConnectorDelegate;


    @Test
    public void canHandle() {
        assertTrue(pluginMessageReceivedNotifier.canHandle(NotificationType.MESSAGE_RECEIVED));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void notifyPlugin(@Mock BackendConnector backendConnector, @Mock DeliverMessageEvent deliverMessageEvent) {
        String messageId = "123";
        Map<String, String> properties = new HashMap<>();


        pluginMessageReceivedNotifier.notifyPlugin(deliverMessageEvent, backendConnector);
        DeliverMessageEvent event = null;
        verify(backendConnectorDelegate).deliverMessage(backendConnector, event = any());
    }
}
