package eu.domibus.core.plugin.notification;

import eu.domibus.common.MessageStatus;
import eu.domibus.common.MessageStatusChangeEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.core.plugin.delegate.BackendConnectorDelegate;
import eu.domibus.messaging.MessageConstants;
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
public class PluginMessageStatusChangeNotifierTest {

    @InjectMocks
    PluginMessageStatusChangeNotifier pluginMessageStatusChangeNotifier;

    @Mock
    protected BackendConnectorDelegate backendConnectorDelegate;

    @Test
    public void canHandle() {
        assertTrue(pluginMessageStatusChangeNotifier.canHandle(NotificationType.MESSAGE_STATUS_CHANGE));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void notifyPlugin(@Mock BackendConnector<?, ?> backendConnector, @Mock MessageStatusChangeEvent messageStatusChangeEvent) {
        String messageId = "123";
        Map<String, String> properties = new HashMap<>();

        String finalRecipient = "finalRecipient";
        String originalSender = "originalSender";
        String service = "myservice";
        String endpoint = "myendpoint";
        String action = "myaction";
        String serviceType = "servicetype";
        properties.put(MessageConstants.FINAL_RECIPIENT, finalRecipient);
        properties.put(MessageConstants.ORIGINAL_SENDER, originalSender);
        properties.put(MessageConstants.SERVICE, service);
        properties.put(MessageConstants.SERVICE_TYPE, serviceType);
        properties.put(MessageConstants.ACTION, action);
        properties.put(MessageConstants.ENDPOINT, endpoint);
        properties.put(MessageConstants.STATUS_FROM, MessageStatus.DOWNLOADED.toString());
        properties.put(MessageConstants.STATUS_TO, MessageStatus.ACKNOWLEDGED.toString());
        properties.put(MessageConstants.CHANGE_TIMESTAMP, String.valueOf(System.currentTimeMillis()));

        pluginMessageStatusChangeNotifier.notifyPlugin(messageStatusChangeEvent, backendConnector);
        MessageStatusChangeEvent event;
        verify(backendConnectorDelegate).messageStatusChanged(backendConnector, event = any());
    }
}
