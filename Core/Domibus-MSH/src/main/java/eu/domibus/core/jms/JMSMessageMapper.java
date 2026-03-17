package eu.domibus.core.jms;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Component;

import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.TextMessage;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;

/**
 * // TODO Documentation
 * @author Cosmin Baciu
 * @since 3.2
 */
@Component
public class JMSMessageMapper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JMSMessageMapper.class);

    public InternalJmsMessage convert(BrokerMessage message) {
        InternalJmsMessage result = new InternalJmsMessage();
        result.setId(message.getId());
        result.setPriority(message.getPriority());
        result.setJmsCorrelationId(message.getCorrelationId());
        result.setContent(message.getContent());
        result.setTimestamp(message.getTimestamp());
        result.setType(message.getType());
        result.setProperties(message.getProperties());
        return result;
    }

    public BrokerMessage convert(Message message) {
        BrokerMessage result = new BrokerMessage();
        if (message == null) {
            return result;
        }

        try {
            result.setId(message.getJMSMessageID());
        } catch (JMSException e) {
            LOG.debug("Could not get JMS message id", e);
        }
        try {
            result.setPriority(message.getJMSPriority());
        } catch (JMSException e) {
            LOG.debug("Could not get JMS priority", e);
        }
        try {
            result.setCorrelationId(message.getJMSCorrelationID());
        } catch (JMSException e) {
            LOG.debug("Could not get JMS correlation id", e);
        }
        try {
            long timestamp = message.getJMSTimestamp();
            if (timestamp > 0) {
                result.setTimestamp(new Date(timestamp));
            }
        } catch (JMSException e) {
            LOG.debug("Could not get JMS timestamp", e);
        }
        try {
            result.setType(message.getJMSType());
        } catch (JMSException e) {
            LOG.debug("Could not get JMS type", e);
        }
        if (message instanceof TextMessage textMessage) {
            try {
                result.setContent(textMessage.getText());
            } catch (JMSException e) {
                LOG.debug("Could not get JMS text body", e);
            }
        }
        try {
            Enumeration<?> propertyNames = message.getPropertyNames();
            while (propertyNames != null && propertyNames.hasMoreElements()) {
                String propertyName = String.valueOf(propertyNames.nextElement());
                Object propertyValue = message.getObjectProperty(propertyName);
                result.setProperty(propertyName, propertyValue == null ? null : String.valueOf(propertyValue));
            }
        } catch (JMSException e) {
            LOG.debug("Could not read JMS properties", e);
        }
        return result;
    }

    public BrokerMessage convert(InternalJmsMessage message) {
        if (message == null) return null;
        BrokerMessage result = new BrokerMessage();
        result.setId(message.getId());
        result.setPriority(message.getPriority());
        result.setCorrelationId(message.getJmsCorrelationId());
        result.setContent(message.getContent());
        result.setTimestamp(message.getTimestamp());
        result.setType(message.getType());
        result.setProperties(message.getProperties());
        return result;
    }

    public List<BrokerMessage> convert(List<InternalJmsMessage> messagesSPI) {
        List<BrokerMessage> result = new ArrayList<>();
        for (InternalJmsMessage internalJmsMessage : messagesSPI) {
            result.add(convert(internalJmsMessage));
        }
        return result;
    }
}
