package eu.domibus.core.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.messaging.MessageConstants;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaBrokerMessageListenerAdapterTest {

    @Test
    void onMessage_convertsKafkaPayloadToBrokerMessage() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        KafkaBrokerMessageListenerAdapter adapter = new KafkaBrokerMessageListenerAdapter(objectMapper);

        BrokerMessage brokerMessage = new BrokerMessage();
        brokerMessage.setId("message-id");
        brokerMessage.setType("ARCHIVED");
        brokerMessage.setCorrelationId("correlation-id");
        brokerMessage.setTimestamp(new Date(1710000000000L));
        brokerMessage.setPriority(7);
        brokerMessage.setProperty(MessageConstants.DOMAIN, "blue");
        brokerMessage.setProperty(MessageConstants.RETRY_COUNT, "2");

        KafkaQueueMessage kafkaQueueMessage = new KafkaQueueMessage();
        kafkaQueueMessage.setMessageType(KafkaQueueMessage.MessageType.TEXT_MESSAGE);
        kafkaQueueMessage.setDomain("blue");
        kafkaQueueMessage.setPayload(brokerMessage);

        ConsumerRecord<String, String> consumerRecord = new ConsumerRecord<>(
                "blue.domibus.internal.dispatch.queue",
                0,
                1L,
                null,
                objectMapper.writeValueAsString(kafkaQueueMessage)
        );

        AtomicReference<BrokerMessage> messageRef = new AtomicReference<>();
        adapter.onMessage(consumerRecord, messageRef::set);

        BrokerMessage message = messageRef.get();
        assertNotNull(message);
        assertEquals("message-id", message.getId());
        assertEquals("correlation-id", message.getCorrelationId());
        assertEquals("ARCHIVED", message.getType());
        assertEquals(1710000000000L, message.getTimestamp().getTime());
        assertEquals(7, message.getPriority());
        assertEquals("blue", message.getStringProperty(MessageConstants.DOMAIN));
        assertTrue(message.getProperties().containsKey(MessageConstants.RETRY_COUNT));
        assertEquals("2", message.getStringProperty(MessageConstants.RETRY_COUNT));
    }
}
