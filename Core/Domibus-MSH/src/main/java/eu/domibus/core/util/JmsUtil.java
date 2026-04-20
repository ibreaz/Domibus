package eu.domibus.core.util;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import jakarta.jms.JMSException;
import jakarta.jms.Message;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_JMS_REDELIVERY_ENABLED;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_JMS_REDELIVERY_ENABLED;

/**
 * @author François Gautier
 * @since 5.0
 */
@Service
public class JmsUtil {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsUtil.class);

    private final DomainContextProvider domainContextProvider;
    private final DomibusPropertyProvider domibusPropertyProvider;

    public JmsUtil(DomainContextProvider domainContextProvider, DomibusPropertyProvider domibusPropertyProvider) {
        this.domainContextProvider = domainContextProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public String getStringPropertySafely(Message message, String variable) {
        String property;
        try {
            property = message.getStringProperty(variable);
        } catch (JMSException e) {
            LOG.debug("Could not get the [{}]", variable, e);
            property = null;
        }
        return property;
    }

    public Long getLongPropertySafely(Message message, String variable) {
        Long property;
        try {
            property = Long.parseLong(message.getStringProperty(variable));
        } catch (NumberFormatException | JMSException e) {
            LOG.debug("Could not get the [{}]", variable, e);
            property = null;
        }
        return property;
    }

    public void setCurrentDomainFromMessage(Message message) {
        String domainCode = getStringPropertySafely(message, MessageConstants.DOMAIN);
        if (StringUtils.isNotEmpty(domainCode)) {
            domainContextProvider.setCurrentDomain(domainCode);
        } else {
            domainContextProvider.clearCurrentDomain();
        }
    }

    public String getMessageTypeSafely(Message message) {
        String type;
        try {
            type = message.getJMSType();
        } catch (JMSException e) {
            LOG.debug("Could not get the message type!", e);
            type = null;
        }
        return type;
    }

    public boolean isMessageTypeSafely(Message message, String type) {
        return StringUtils.equals(type, getMessageTypeSafely(message));
    }

    public void logRedeliveryDetails(Message message, DomibusLogger logger) {
        if (!logger.isInfoEnabled() || !domibusPropertyProvider.getBooleanProperty(DOMIBUS_LOGGING_JMS_REDELIVERY_ENABLED)) {
            return;
        }

        try {
            if (message.getJMSRedelivered()) {
                logger.info("JMS Message with ID [{}] is being redelivered. JMSXDeliveryCount: [{}], JMSTimestamp: [{}], JMSCorrelationID: [{}]", message.getJMSMessageID(), message.getIntProperty("JMSXDeliveryCount"), message.getJMSTimestamp(), message.getJMSCorrelationID());
            }
        } catch (Exception e) {
            logger.warn("Could not get the JMS redelivery details", e);
        }
    }
}
