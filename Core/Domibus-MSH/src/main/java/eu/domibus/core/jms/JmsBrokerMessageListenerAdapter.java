package eu.domibus.core.jms;

import eu.domibus.core.message.BrokerMessageListener;
import org.springframework.stereotype.Service;

import jakarta.jms.MessageListener;

/**
 * Adapts JMS messages to the transport-neutral {@link BrokerMessageListener} contract.
 */
@Service
public class JmsBrokerMessageListenerAdapter {

    private final JMSMessageMapper jmsMessageMapper;

    public JmsBrokerMessageListenerAdapter(JMSMessageMapper jmsMessageMapper) {
        this.jmsMessageMapper = jmsMessageMapper;
    }

    public MessageListener createMessageListener(BrokerMessageListener brokerMessageListener) {
        return message -> brokerMessageListener.onMessage(jmsMessageMapper.convert(message));
    }
}
