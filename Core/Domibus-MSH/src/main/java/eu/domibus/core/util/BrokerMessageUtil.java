package eu.domibus.core.util;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

/**
 * Utility helpers for transport-neutral broker messages.
 */
@Service
public class BrokerMessageUtil {

    private final DomainContextProvider domainContextProvider;

    public BrokerMessageUtil(DomainContextProvider domainContextProvider) {
        this.domainContextProvider = domainContextProvider;
    }

    public String getStringPropertySafely(BrokerMessage message, String variable) {
        return message == null ? null : message.getStringProperty(variable);
    }

    public Long getLongPropertySafely(BrokerMessage message, String variable) {
        String property = getStringPropertySafely(message, variable);
        if (StringUtils.isBlank(property)) {
            return null;
        }
        try {
            return Long.parseLong(property);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void setCurrentDomainFromMessage(BrokerMessage message) {
        String domainCode = getStringPropertySafely(message, MessageConstants.DOMAIN);
        if (StringUtils.isNotEmpty(domainCode)) {
            domainContextProvider.setCurrentDomain(domainCode);
        } else {
            domainContextProvider.clearCurrentDomain();
        }
    }

    public String getMessageTypeSafely(BrokerMessage message) {
        return message == null ? null : message.getType();
    }

    public boolean isMessageTypeSafely(BrokerMessage message, String type) {
        return StringUtils.equals(type, getMessageTypeSafely(message));
    }
}
