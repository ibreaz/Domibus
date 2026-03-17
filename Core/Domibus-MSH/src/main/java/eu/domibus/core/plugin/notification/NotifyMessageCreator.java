package eu.domibus.core.plugin.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.jms.BrokerMessageBuilder;
import eu.domibus.api.model.MSHRole;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.notification.AsyncNotificationConfiguration;

import java.util.HashMap;
import java.util.Map;

/**
 * @author Christian Koch, Stefan Mueller
 */
public class NotifyMessageCreator {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NotifyMessageCreator.class);

    private final  MSHRole mshRole;
    private NotificationType notificationType;
    private Map<String, String> properties;
    private final ObjectMapper objectMapper;


    public NotifyMessageCreator(MSHRole mshRole,
                                final NotificationType notificationType, final Map<String, String> properties,
                                final ObjectMapper objectMapper) {
        this.notificationType = notificationType;
        this.properties = properties;
        this.mshRole = mshRole;
        this.objectMapper = objectMapper;
    }


    public BrokerMessage createMessage(MessageEvent messageEvent) {
        final BrokerMessageBuilder brokerMessageBuilder = BrokerMessageBuilder.create();
        if (properties != null) {
            brokerMessageBuilder.properties(new HashMap<>(properties));
        }

        brokerMessageBuilder.property(MessageConstants.MESSAGE_ENTITY_ID, String.valueOf(messageEvent.getMessageEntityId()));
        brokerMessageBuilder.property(MessageConstants.MESSAGE_ID, messageEvent.getMessageId());
        brokerMessageBuilder.property(MessageConstants.MSH_ROLE, mshRole!=null ? mshRole.name() : null);
        brokerMessageBuilder.property(MessageConstants.NOTIFICATION_TYPE, notificationType.name());
        String eventSerialized = null;
        try {
            eventSerialized = objectMapper.writeValueAsString(messageEvent);
        } catch (JsonProcessingException e) {
            LOG.error("Error during serializing event of type [{}] with messageId: [{}], entityId: [{}]", messageEvent.getClass().getName(),
                    messageEvent.getMessageId(), messageEvent.getMessageEntityId());
        }

        brokerMessageBuilder.content(eventSerialized);
        brokerMessageBuilder.property(AsyncNotificationConfiguration.BODY, eventSerialized);
        brokerMessageBuilder.property(AsyncNotificationConfiguration.EVENT_CLASS, messageEvent.getClass().getName());

        return brokerMessageBuilder.build();
    }

    public MSHRole getMshRole() {
        return mshRole;
    }

    public NotificationType getNotificationType() {
        return notificationType;
    }
}
