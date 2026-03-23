package eu.domibus.core.plugin;

import eu.domibus.common.*;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.AbstractBackendConnector;
import eu.domibus.plugin.transformer.MessageRetrievalTransformer;
import eu.domibus.plugin.transformer.MessageSubmissionTransformer;

/**
 * Default no-op backend connector used as a fallback when no real plugin/connector is deployed.
 * Prevents Spring context failure due to missing {@code List<BackendConnector<?, ?>>} bean.
 *
 * @author Domibus
 * @since 5.1
 */
public class MockBackendConnector extends AbstractBackendConnector<Object, Object> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MockBackendConnector.class);

    public static final String MOCK_BACKEND_CONNECTOR_NAME = "mockBackendConnector";

    public MockBackendConnector() {
        super(MOCK_BACKEND_CONNECTOR_NAME);
    }

    @Override
    public MessageSubmissionTransformer<Object> getMessageSubmissionTransformer() {
        return null;
    }

    @Override
    public MessageRetrievalTransformer<Object> getMessageRetrievalTransformer() {
        return null;
    }

    @Override
    public void messageReceiveFailed(MessageReceiveFailureEvent event) {
        LOG.debug("MockBackendConnector [{}]: messageReceiveFailed", MOCK_BACKEND_CONNECTOR_NAME);
    }

    @Override
    public void deliverMessage(DeliverMessageEvent event) {
        LOG.debug("MockBackendConnector [{}]: deliverMessage", MOCK_BACKEND_CONNECTOR_NAME);
    }

    @Override
    public void messageSendSuccess(MessageSendSuccessEvent event) {
        LOG.debug("MockBackendConnector [{}]: messageSendSuccess", MOCK_BACKEND_CONNECTOR_NAME);
    }

    @Override
    public void messageSendFailed(MessageSendFailedEvent event) {
        LOG.debug("MockBackendConnector [{}]: messageSendFailed", MOCK_BACKEND_CONNECTOR_NAME);
    }
}
