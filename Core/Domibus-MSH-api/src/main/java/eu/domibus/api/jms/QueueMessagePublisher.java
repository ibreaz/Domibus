package eu.domibus.api.jms;

/**
 * Publishes asynchronous messages to the configured queue transport.
 */
public interface QueueMessagePublisher {

    void sendMessageToQueue(BrokerMessage message, String destination);

    void sendMessageToNotificationQueue(BrokerMessage message, String destination);

    void sendMessageToDispatchQueue(BrokerMessage message, String destination);

    void sendMapMessageToQueue(BrokerMessage message, String destination);

    void convertAndSendToQueue(Object message, String destination, String selector);
}
