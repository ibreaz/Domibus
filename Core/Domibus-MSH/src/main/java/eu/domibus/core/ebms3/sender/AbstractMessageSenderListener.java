package eu.domibus.core.ebms3.sender;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.message.BrokerMessageListener;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.multitenancy.DomibusDomainException;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.MDCKey;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
public abstract class AbstractMessageSenderListener implements BrokerMessageListener {

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected MessageSenderService messageSenderService;

    @Autowired
    protected UserMessageDefaultService userMessageService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected DateUtilImpl dateUtil;

    @Override
    @MDCKey(cleanOnStart = true, cleanAllCustom = true)
    public void onMessage(final BrokerMessage message) {
        String messageId = message.getStringProperty(MessageConstants.MESSAGE_ID);
        String messageEntityId = message.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID);
        String domainCode = message.getStringProperty(MessageConstants.DOMAIN);
        Long enqueuedTimestamp = message.getTimestamp() == null ? null : message.getTimestamp().getTime();
        processMessage(messageId, messageEntityId, domainCode, enqueuedTimestamp);
    }

    protected void processMessage(String messageId, String messageEntityId, String domainCode, Long enqueuedTimestamp) {
        Long messageEntityIdValue = null;
        if (StringUtils.isNotBlank(messageEntityId)) {
            try {
                messageEntityIdValue = Long.valueOf(messageEntityId);
            } catch (final NumberFormatException nfe) {
                getLogger().trace("Error getting message properties", nfe);
            }
        }
        if (StringUtils.isBlank(messageId)) {
            getLogger().error("Message ID is empty: could not send message");
            return;
        }
        if (messageEntityIdValue == null) {
            getLogger().error("Message entity ID is empty: could not send message");
            return;
        }
        if (StringUtils.isBlank(domainCode)) {
            getLogger().error("Domain is empty: could not send message");
            return;
        }

        try {
            domainContextProvider.setCurrentDomainWithValidation(domainCode);
        } catch (DomibusDomainException ex) {
            getLogger().error("Invalid domain: [{}]", domainCode, ex);
            return;
        }

        validateEnqueuedMessageDuration(enqueuedTimestamp, messageId);

        getLogger().putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
        getLogger().putMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID, String.valueOf(messageEntityIdValue));
        getLogger().debug("Sending message ID [{}] for domain [{}]", messageId, domainCode);

        sendUserMessage(messageId, messageEntityIdValue);

        getLogger().debug("Finished sending message ID [{}] for domain [{}]", messageId, domainCode);
    }

    protected void validateEnqueuedMessageDuration(Long timestamp, String messageId) {
        if (getLogger().isDebugEnabled()) {
            getLogger().debug("Validating the enqueued duration for [{}]", messageId);

            Integer maxMinutesEnqueued = domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            if (maxMinutesEnqueued <= 0) {
                getLogger().debug("Maximum allowed time in minutes is currently ignored [{}]", maxMinutesEnqueued);
                return;
            }

            if (timestamp != null && timestamp > 0 && dateUtil.getDateMinutesAgo(maxMinutesEnqueued).getTime() > timestamp) {
                getLogger().warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", messageId, maxMinutesEnqueued);
            }
        }
    }

    public abstract DomibusLogger getLogger();

    public abstract void sendUserMessage(final String messageId, Long messageEntityId);
}
