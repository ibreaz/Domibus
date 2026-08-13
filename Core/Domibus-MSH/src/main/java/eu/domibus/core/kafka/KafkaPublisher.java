package eu.domibus.core.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusGeneralConstants.JSON_MAPPER_BEAN;

@Service
public class KafkaPublisher {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KafkaPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final DomainContextProvider domainContextProvider;
    private final KafkaTopicResolver kafkaTopicResolver;

    public KafkaPublisher(KafkaTemplate<String, String> kafkaTemplate,
                          @Qualifier(JSON_MAPPER_BEAN) ObjectMapper objectMapper,
                          DomainContextProvider domainContextProvider,
                          KafkaTopicResolver kafkaTopicResolver) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.domainContextProvider = domainContextProvider;
        this.kafkaTopicResolver = kafkaTopicResolver;
    }

    @Timer(clazz = KafkaPublisher.class, value = "sendMessageToKafkaDispatchQueue_text")
    @Counter(clazz = KafkaPublisher.class, value = "sendMessageToKafkaDispatchQueue_text")
    public void sendMessageToDispatchQueue(BrokerMessage message, String destination) {
        publishMessage(message, destination, KafkaQueueMessage.MessageType.TEXT_MESSAGE);
    }

    @Timer(clazz = KafkaPublisher.class, value = "sendMessageToKafkaNotificationQueue_text")
    @Counter(clazz = KafkaPublisher.class, value = "sendMessageToKafkaNotificationQueue_text")
    public void sendMessageToNotificationQueue(BrokerMessage message, String destination) {
        publishMessage(message, destination, KafkaQueueMessage.MessageType.TEXT_MESSAGE);
    }

    @Timer(clazz = KafkaPublisher.class, value = "sendMessageToKafkaQueue_text")
    @Counter(clazz = KafkaPublisher.class, value = "sendMessageToKafkaQueue_text")
    public void sendMessageToQueue(BrokerMessage message, String destination) {
        publishMessage(message, destination, KafkaQueueMessage.MessageType.TEXT_MESSAGE);
    }

    @Timer(clazz = KafkaPublisher.class, value = "sendMessageToKafkaQueue_map")
    @Counter(clazz = KafkaPublisher.class, value = "sendMessageToKafkaQueue_map")
    public void sendMapMessageToQueue(BrokerMessage message, String destination) {
        publishMessage(message, destination, KafkaQueueMessage.MessageType.MAP_MESSAGE);
    }

    public void convertAndSendToQueue(Object message, String destination, String selector) {
        String currentDomain = getCurrentDomainCode();
        KafkaQueueMessage kafkaQueueMessage = new KafkaQueueMessage();
        kafkaQueueMessage.setMessageType(KafkaQueueMessage.MessageType.OBJECT_MESSAGE);
        kafkaQueueMessage.setDestination(destination);
        kafkaQueueMessage.setOriginalQueue(destination);
        kafkaQueueMessage.setSelector(selector);
        kafkaQueueMessage.setDomain(currentDomain);
        kafkaQueueMessage.setPayloadClass(message == null ? null : message.getClass().getName());
        kafkaQueueMessage.setPayload(message);

        final String topic = kafkaTopicResolver.resolveTopic(destination, currentDomain);
        LOG.info("Sending Kafka queue message to topic {}", topic);
        publish(topic, kafkaQueueMessage);
    }

    public void publish(String topic, Object payload) {
        try {
            kafkaTemplate.send(topic, objectMapper.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            LOG.error("Could not serialize payload for Kafka topic [{}]", topic, e);
            throw new IllegalStateException("Could not serialize Kafka payload for topic [" + topic + "]", e);
        }
    }

    protected void publishMessage(BrokerMessage message, String destination, KafkaQueueMessage.MessageType messageType) {
        message.getProperties().put(BrokerMessage.PROPERTY_ORIGINAL_QUEUE, destination);
        String currentDomain = getCurrentDomainCode();
        if (currentDomain != null) {
            message.getProperties().put(MessageConstants.DOMAIN, currentDomain);
        }

        KafkaQueueMessage kafkaQueueMessage = new KafkaQueueMessage();
        kafkaQueueMessage.setMessageType(messageType);
        kafkaQueueMessage.setDestination(destination);
        kafkaQueueMessage.setOriginalQueue(destination);
        kafkaQueueMessage.setDomain(currentDomain);
        kafkaQueueMessage.setPayloadClass(message.getClass().getName());
        kafkaQueueMessage.setPayload(message);

        publish(kafkaTopicResolver.resolveTopic(destination, currentDomain), kafkaQueueMessage);
    }

    protected String getCurrentDomainCode() {
        Domain currentDomain = domainContextProvider.getCurrentDomainSafely();
        return currentDomain == null ? null : currentDomain.getCode();
    }
}
