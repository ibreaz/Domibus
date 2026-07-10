package eu.domibus.core.jms;

import eu.domibus.api.jms.JMSMessageBuilder;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.common.MSHRole;
import eu.domibus.messaging.MessageConstants;


/**
 * @author Christian Koch, Stefan Mueller
 */
public class DispatchMessageCreator {

    private final String messageId;
    private final Long entityId;
    private final String refToMessageId;

    public DispatchMessageCreator(final String messageId, final Long entityId) {
        this(messageId, entityId, null);
    }

    public DispatchMessageCreator(final String messageId, final Long entityId, final String refToMessageId) {
        this.messageId = messageId;
        this.entityId = entityId;
        this.refToMessageId = refToMessageId;
    }

    public JmsMessage createMessage() {

        return JMSMessageBuilder
                .create()
                .property(MessageConstants.MESSAGE_ID, messageId)
                .property(MessageConstants.MSH_ROLE, MSHRole.SENDING.name())
                .property(MessageConstants.MESSAGE_ENTITY_ID, String.valueOf(entityId))
                .property(MessageConstants.REF_TO_MESSAGE_ID, refToMessageId)
                .build();
    }

}
