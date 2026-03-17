package eu.domibus.core.jms;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.jms.BrokerMessageBuilder;
import eu.domibus.common.MSHRole;
import eu.domibus.messaging.MessageConstants;


/**
 * @author Christian Koch, Stefan Mueller
 */
public class DispatchMessageCreator {

    private final String messageId;
    private final Long entityId;

    public DispatchMessageCreator(final String messageId, final Long entityId) {
        this.messageId = messageId;
        this.entityId = entityId;
    }

    public BrokerMessage createMessage() {
        return BrokerMessageBuilder
                .create()
                .property(MessageConstants.MESSAGE_ID, messageId)
                .property(MessageConstants.MSH_ROLE, MSHRole.SENDING.name())
                .property(MessageConstants.MESSAGE_ENTITY_ID, String.valueOf(entityId))
                .build();
    }

}
