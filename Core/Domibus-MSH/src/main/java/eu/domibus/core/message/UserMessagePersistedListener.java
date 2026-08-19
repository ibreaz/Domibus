package eu.domibus.core.message;

import eu.domibus.api.usermessage.UserMessagePersistedEvent;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.logging.MDCKey;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens to events related to transactions
 *
 * @author maierga
 * @since 5.2.2
 */
@Component
public class UserMessagePersistedListener {

    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessagePersistedListener.class);

    /**
     * On transaction commit, the incoming message is really saved in the database, add a business log for it.
     * The event is not received when the transaction is rolled back, for instance for a duplicate message.
     */
    @MDCKey({DomibusLogger.MDC_MESSAGE_ID, DomibusLogger.MDC_MESSAGE_ROLE, DomibusLogger.MDC_MESSAGE_ENTITY_ID})
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleEvent(UserMessagePersistedEvent persistedEvent) {
        restoreMDCContext(persistedEvent);
        LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PERSISTED);
    }

    /**
     * The listener runs after the method that saved the message returned, so the MDC keys are set again from the event.
     */
    protected void restoreMDCContext(UserMessagePersistedEvent persistedEvent) {
        final String messageId = persistedEvent.getMessageId();
        final String messageRole = persistedEvent.getMshRole();
        if (StringUtils.isNotBlank(messageId)) {
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
        }
        if (StringUtils.isNotBlank(messageRole)) {
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ROLE, messageRole);
        }
        LOG.putMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID, String.valueOf(persistedEvent.getEntityId()));
    }
}
