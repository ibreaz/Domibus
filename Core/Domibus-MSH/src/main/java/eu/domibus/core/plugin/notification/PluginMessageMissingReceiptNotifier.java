package eu.domibus.core.plugin.notification;

import eu.domibus.common.NotificationType;
import eu.domibus.common.ReceiptMissingEvent;
import eu.domibus.core.plugin.delegate.BackendConnectorDelegate;
import eu.domibus.plugin.BackendConnector;
import org.springframework.stereotype.Service;

/**
 * @author François GAUTIER
 * @since 5.2
 */
@Service
public class PluginMessageMissingReceiptNotifier implements PluginEventNotifier<ReceiptMissingEvent> {

    protected BackendConnectorDelegate backendConnectorDelegate;

    public PluginMessageMissingReceiptNotifier(BackendConnectorDelegate backendConnectorDelegate) {
        this.backendConnectorDelegate = backendConnectorDelegate;
    }

    @Override
    public boolean canHandle(NotificationType notificationType) {
        return NotificationType.RECEIPT_MISSING == notificationType;
    }

    @Override
    public void notifyPlugin(ReceiptMissingEvent messageEvent, BackendConnector<?, ?> backendConnector) {
        backendConnectorDelegate.receiptIsMissing(backendConnector, messageEvent);
    }
}
