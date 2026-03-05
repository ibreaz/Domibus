package eu.domibus.core.plugin.notification;

import eu.domibus.common.NotificationType;
import eu.domibus.common.PayloadProcessingFailedEvent;
import eu.domibus.core.plugin.delegate.BackendConnectorDelegate;
import eu.domibus.plugin.BackendConnector;
import org.springframework.stereotype.Service;

/**
 * Notifier for payload processing failure events.
 * Routes PayloadProcessingFailedEvent to plugins via BackendConnectorDelegate.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class PluginPayloadProcessingFailedNotifier implements PluginEventNotifier<PayloadProcessingFailedEvent> {

    protected BackendConnectorDelegate backendConnectorDelegate;

    public PluginPayloadProcessingFailedNotifier(BackendConnectorDelegate backendConnectorDelegate) {
        this.backendConnectorDelegate = backendConnectorDelegate;
    }

    @Override
    public boolean canHandle(NotificationType notificationType) {
        return NotificationType.PAYLOAD_PROCESSING_FAILED == notificationType;
    }

    @Override
    public void notifyPlugin(PayloadProcessingFailedEvent messageEvent, BackendConnector<?, ?> backendConnector) {
        backendConnectorDelegate.payloadProcessingFailed(backendConnector, messageEvent);
    }
}
