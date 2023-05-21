package eu.domibus.core.plugin.notification;

import eu.domibus.api.jms.JMSMessageBuilder;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.common.NotificationType;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;

import java.util.Map;

/**
 * @author Christian Koch, Stefan Mueller
 */
public class NotifyMessageCreator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NotifyMessageCreator.class);

    private final Long messageEntityId;
    private final String messageId;
    private NotificationType notificationType;
    private Map<String, String> properties;

    public NotifyMessageCreator(final long messageEntityId, final String messageId, final NotificationType notificationType, final Map<String, String> properties) {
        this.messageEntityId = messageEntityId;
        this.messageId = messageId;
        this.notificationType = notificationType;
        this.properties = properties;
    }

    public JmsMessage createMessage() {
        LOG.info("\n\n~~~~~~~~~~~~~~~~~ createMessage\n\n\n");
        final JMSMessageBuilder jmsMessageBuilder = JMSMessageBuilder.create();
        LOG.info("\n\n~~~~~~~~~~~~~~~~~ createMessage 2\n\n\n");
        if (properties != null) {
            LOG.info("\n\n~~~~~~~~~~~~~~~~~ createMessage 3\n\n\n");
            jmsMessageBuilder.properties(properties);
        }
        LOG.info("\n\n~~~~~~~~~~~~~~~~~ createMessage 4\n\n\n");
        jmsMessageBuilder.property(MessageConstants.MESSAGE_ENTITY_ID, String.valueOf(messageEntityId));
        jmsMessageBuilder.property(MessageConstants.MESSAGE_ID, messageId);
        jmsMessageBuilder.property(MessageConstants.NOTIFICATION_TYPE, notificationType.name());

        LOG.info("\n\n~~~~~~~~~~~~~~~~~ createMessage 5\n\n\n");
        return jmsMessageBuilder.build();
    }

    public Long getMessageEntityId() {
        return messageEntityId;
    }

    public String getMessageId() {
        return messageId;
    }

    public NotificationType getNotificationType() {
        return notificationType;
    }
}
