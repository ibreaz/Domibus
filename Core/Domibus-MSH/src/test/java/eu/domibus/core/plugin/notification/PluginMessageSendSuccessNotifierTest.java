package eu.domibus.core.plugin.notification;

import eu.domibus.common.MessageSendSuccessEvent;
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
public class PluginMessageSendSuccessNotifierTest {

    @InjectMocks
    PluginMessageSendSuccessNotifier pluginMessageSendSuccessNotifier;

    @Mock
    protected BackendConnectorDelegate backendConnectorDelegate;

    @Test
    public void canHandle() {
        assertTrue(pluginMessageSendSuccessNotifier.canHandle(NotificationType.MESSAGE_SEND_SUCCESS));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void notifyPlugin(@Mock BackendConnector backendConnector, @Mock MessageSendSuccessEvent messageSendSuccessEvent) {
        String messageId = "123";
        Map<String, String> properties = new HashMap<>();


        pluginMessageSendSuccessNotifier.notifyPlugin(messageSendSuccessEvent, backendConnector);
        MessageSendSuccessEvent event = null;
        verify(backendConnectorDelegate).messageSendSuccess(backendConnector, event = any());
    }
}
