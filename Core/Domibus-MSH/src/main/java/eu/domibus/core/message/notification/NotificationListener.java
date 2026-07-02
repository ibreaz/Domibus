package eu.domibus.core.message.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.core.message.BrokerMessageListener;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.core.plugin.notification.PluginEventNotifier;
import eu.domibus.core.plugin.notification.PluginEventNotifierProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.MDCKey;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.notification.AsyncNotificationConfiguration;
import org.springframework.stereotype.Service;

/**
 * @author lacarad
 * @since 5.2
 */
@Service
public class NotificationListener implements BrokerMessageListener {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NotificationListener.class);

    protected final AuthUtils authUtils;
    protected final DomainContextProvider domainContextProvider;

    protected final PluginEventNotifierProvider pluginEventNotifierProvider;
    protected final AsyncNotificationConfigurationService asyncNotificationConfigurationService;
    protected final ObjectMapper objectMapper;
    protected AsyncNotificationConfiguration asyncNotificationConfiguration;

    public NotificationListener(DomainContextProvider domainContextProvider,
                                PluginEventNotifierProvider pluginEventNotifierProvider,
                                AuthUtils authUtils, AsyncNotificationConfigurationService asyncNotificationConfigurationService, ObjectMapper objectMapper) {
        this.domainContextProvider = domainContextProvider;
        this.pluginEventNotifierProvider = pluginEventNotifierProvider;
        this.authUtils = authUtils;
        this.asyncNotificationConfigurationService = asyncNotificationConfigurationService;
        this.objectMapper = objectMapper;

        asyncNotificationConfiguration = asyncNotificationConfigurationService.getAsyncPluginConfiguration("Jms");
    }

    @Timer(clazz = NotificationListener.class, value = "onMessage")
    @Counter(clazz = NotificationListener.class, value = "onMessage")
    @MDCKey(cleanOnStart = true, cleanAllCustom = true)
    public void onMessage(final BrokerMessage message) {
        authUtils.runWithSecurityContext(() -> doOnMessage(message),
                "notif", "notif", AuthRole.ROLE_ADMIN);
    }

    public void doOnMessage(final BrokerMessage message) {
        LOG.info("Processing message in NotificationListener");
        try {
            final String messageId = message.getStringProperty(MessageConstants.MESSAGE_ID);
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);

            final String entityId = message.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID);
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID, entityId);

            final String role = message.getStringProperty(MessageConstants.MSH_ROLE);
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ROLE, role);

            final String domainCode = message.getStringProperty(MessageConstants.DOMAIN);
            LOG.info("Processing message ID [{}] for domain [{}]", messageId, domainCode);
            domainContextProvider.setCurrentDomainWithValidation(domainCode);

            final NotificationType notificationType = NotificationType.valueOf(message.getStringProperty(MessageConstants.NOTIFICATION_TYPE));

            LOG.info("Received message with messageId [{}] and notification type [{}]", messageId, notificationType);

            PluginEventNotifier pluginEventNotifier = pluginEventNotifierProvider.getPluginEventNotifier(notificationType);
            if (pluginEventNotifier == null) {
                LOG.warn("Could not get plugin event notifier for notification type [{}]", notificationType);
                return;
            }

            // deserialize the message body into the correct MessageEvent instance
            String serializedBody = message.getStringProperty(AsyncNotificationConfiguration.BODY);
            String eventClass = message.getStringProperty(AsyncNotificationConfiguration.EVENT_CLASS);
            MessageEvent event = (MessageEvent) objectMapper.readValue(serializedBody, Class.forName(eventClass, true, this.getClass().getClassLoader()));

            LOG.info("Calling the plugin notifier for the event type [{}] with the following content: [{}]", eventClass, serializedBody);
            pluginEventNotifier.notifyPlugin(event, asyncNotificationConfiguration.getBackendConnector());
        } catch (Exception ex) { //NOSONAR To catch every exception thrown by all plugins.
            LOG.error("Error occurred during the plugin notification process of the message", ex);
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Error occurred during the plugin notification process of the message", ex.getCause());
        } finally {
            LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ID);
            LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID);
            LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ROLE);
        }
    }
}
