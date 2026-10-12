package eu.domibus.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.plugin.BackendConnectorHelper;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.notification.PluginEventNotifierProvider;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.jms.spi.InternalJMSConstants;
import jakarta.jms.Queue;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusGeneralConstants.JSON_MAPPER_BEAN;

/**
 * @since 5.2.2
 * @author Sebastian-Ion TINCU
 */
@Primary
@Service
public class BackendNotificationServiceSync extends BackendNotificationService {

        public BackendNotificationServiceSync(JMSManager jmsManager, RoutingService routingService, AsyncNotificationConfigurationService asyncNotificationConfigurationService,
                                              UserMessageLogDao userMessageLogDao, @Qualifier(InternalJMSConstants.UNKNOWN_RECEIVER_QUEUE) Queue unknownReceiverQueue, UserMessageDao userMessageDao,
                                              DomibusPropertyProvider domibusPropertyProvider, EventService eventService,
                                              UserMessageServiceHelper userMessageServiceHelper, PluginEventNotifierProvider pluginEventNotifierProvider,
                                              BackendConnectorProvider backendConnectorProvider, BackendConnectorHelper backendConnectorHelper,
                                              BackendConnectorService backendConnectorService, @Qualifier(JSON_MAPPER_BEAN) ObjectMapper objectMapper) {
            super(jmsManager, routingService, asyncNotificationConfigurationService, userMessageLogDao, unknownReceiverQueue, userMessageDao, domibusPropertyProvider, eventService, userMessageServiceHelper, pluginEventNotifierProvider, backendConnectorProvider, backendConnectorHelper, backendConnectorService, objectMapper);
        }

    private volatile boolean asyncNotification = false;

    @Override
    public Boolean isAsyncNotification(Boolean legConfigurationAsyncNotification) {
        return asyncNotification;
    }

    /**
     * Forces the asynchronous notification of the backends (synchronous by default).
     * Tests changing it must call {@link #reset()} afterwards since this bean is shared by the Spring context.
     */
    public void setAsyncNotification(boolean asyncNotification) {
        this.asyncNotification = asyncNotification;
    }

    public void reset() {
        this.asyncNotification = false;
    }
}
