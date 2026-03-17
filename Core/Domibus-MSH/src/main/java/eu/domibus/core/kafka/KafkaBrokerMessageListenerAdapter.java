package eu.domibus.core.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.core.message.BrokerMessageListener;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.Date;

import static eu.domibus.api.property.DomibusGeneralConstants.JSON_MAPPER_BEAN;

/**
 * Adapts Kafka queue payloads to the transport-neutral broker message listener contract.
 */
@Service
public class KafkaBrokerMessageListenerAdapter {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KafkaBrokerMessageListenerAdapter.class);

    private final ObjectMapper objectMapper;

    public KafkaBrokerMessageListenerAdapter(@Qualifier(JSON_MAPPER_BEAN) ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void onMessage(ConsumerRecord<String, String> consumerRecord, BrokerMessageListener messageListener) {
        try {
            BrokerMessage brokerMessage = getBrokerMessage(consumerRecord);
            messageListener.onMessage(brokerMessage);
        } catch (JsonProcessingException e) {
            LOG.error("Could not deserialize Kafka record [topic={}, partition={}, offset={}]",
                    consumerRecord.topic(), consumerRecord.partition(), consumerRecord.offset(), e);
        }
    }

    protected BrokerMessage getBrokerMessage(ConsumerRecord<String, String> consumerRecord) throws JsonProcessingException {
        KafkaQueueMessage kafkaQueueMessage = objectMapper.readValue(consumerRecord.value(), KafkaQueueMessage.class);
        BrokerMessage brokerMessage = objectMapper.convertValue(kafkaQueueMessage.getPayload(), BrokerMessage.class);
        if (StringUtils.isBlank(brokerMessage.getStringProperty(MessageConstants.DOMAIN)) && StringUtils.isNotBlank(kafkaQueueMessage.getDomain())) {
            brokerMessage.setProperty(MessageConstants.DOMAIN, kafkaQueueMessage.getDomain());
        }
        if (StringUtils.isBlank(brokerMessage.getStringProperty(BrokerMessage.PROPERTY_ORIGINAL_QUEUE)) && StringUtils.isNotBlank(kafkaQueueMessage.getOriginalQueue())) {
            brokerMessage.setProperty(BrokerMessage.PROPERTY_ORIGINAL_QUEUE, kafkaQueueMessage.getOriginalQueue());
        }
        if (brokerMessage.getTimestamp() == null) {
            brokerMessage.setTimestamp(new Date(consumerRecord.timestamp()));
        }
        return brokerMessage;
    }
}
