package eu.domibus.core.jms;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.QueueMessagePublisher;
import eu.domibus.core.kafka.KafkaPublisher;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Service
@Primary
public class QueueMessagePublisherImpl implements QueueMessagePublisher {

    private final JMSManager jmsManager;
    private final KafkaPublisher kafkaPublisher;
    private final AsyncQueuePublisherTypeProvider asyncQueuePublisherTypeProvider;

    public QueueMessagePublisherImpl(JMSManager jmsManager,
                                     KafkaPublisher kafkaPublisher,
                                     AsyncQueuePublisherTypeProvider asyncQueuePublisherTypeProvider) {
        this.jmsManager = jmsManager;
        this.kafkaPublisher = kafkaPublisher;
        this.asyncQueuePublisherTypeProvider = asyncQueuePublisherTypeProvider;
    }

    @Override
    public void sendMessageToQueue(BrokerMessage message, String destination) {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            jmsManager.sendMessageToQueue(message, destination);
            return;
        }
        kafkaPublisher.sendMessageToQueue(message, destination);
    }

    @eu.domibus.core.metrics.Timer(clazz = QueueMessagePublisherImpl.class, value = "sendMessageToNotificationQueue")
    @eu.domibus.core.metrics.Counter(clazz = QueueMessagePublisherImpl.class, value = "sendMessageToNotificationQueue")
    @Override
    public void sendMessageToNotificationQueue(BrokerMessage message, String destination) {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            jmsManager.sendMessageToNotificationQueue(message, destination);
            return;
        }
        kafkaPublisher.sendMessageToNotificationQueue(message, destination);
    }

    @eu.domibus.core.metrics.Timer(clazz = QueueMessagePublisherImpl.class, value = "sendMessageToDispatchQueue")
    @eu.domibus.core.metrics.Counter(clazz = QueueMessagePublisherImpl.class, value = "sendMessageToDispatchQueue")
    @Override
    public void sendMessageToDispatchQueue(BrokerMessage message, String destination) {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            jmsManager.sendMessageToDispatchQueue(message, destination);
            return;
        }
        kafkaPublisher.sendMessageToDispatchQueue(message, destination);
    }

    @Override
    public void sendMapMessageToQueue(BrokerMessage message, String destination) {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            jmsManager.sendMapMessageToQueue(message, destination);
            return;
        }
        kafkaPublisher.sendMapMessageToQueue(message, destination);
    }

    @Override
    public void convertAndSendToQueue(Object message, String destination, String selector) {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            jmsManager.convertAndSendToQueue(message, destination, selector);
            return;
        }
        kafkaPublisher.convertAndSendToQueue(message, destination, selector);
    }
}
