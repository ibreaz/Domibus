package eu.domibus.poc.udq;

import eu.domibus.poc.udq.JmsMessage;

public interface JMSManager {

    void sendMessageToQueue(JmsMessage message, String destination);

}
