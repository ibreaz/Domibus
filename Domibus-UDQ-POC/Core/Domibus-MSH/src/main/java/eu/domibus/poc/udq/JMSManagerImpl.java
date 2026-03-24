package eu.domibus.poc.udq;

import eu.domibus.poc.udq.JmsMessage;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Component;

import javax.jms.ConnectionFactory;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;

/**
 * Minimal JMSManager implementation for the UDQ POC.
 * Only implements sendMessageToQueue as required by TestUDQResource.
 */
@Component
public class JMSManagerImpl implements JMSManager {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JMSManagerImpl.class);

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Override
    public void sendMessageToQueue(JmsMessage message, String destination) {
        LOG.debug("Sending message to queue [{}]", destination);
        JmsTemplate jmsTemplate = new JmsTemplate(connectionFactory);
        jmsTemplate.send(destination, session -> session.createTextMessage(message.getContent()));
    }
}
