package eu.domibus.core.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.messaging.MessageConstants;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.Verifications;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

@ExtendWith(JMockitExtension.class)
class KafkaPublisherTest {

    @Tested
    KafkaPublisher kafkaPublisher;

    @Injectable
    KafkaTopicResolver kafkaTopicResolver;

    @Injectable
    KafkaTemplate<String, String> kafkaTemplate;

    @Injectable
    ObjectMapper objectMapper;

    @Injectable
    DomainContextProvider domainContextProvider;

    @Test
    void sendMessageToQueue_wrapsPayload() throws Exception {
        BrokerMessage message = new BrokerMessage();
        Domain domain = new Domain("blue", "Blue Domain");

        new Expectations() {{
            domainContextProvider.getCurrentDomainSafely();
            result = domain;

            kafkaTopicResolver.resolveTopic("domibus.internal.send.queue", "blue");
            result = "blue.domibus.internal.send.queue";

            objectMapper.writeValueAsString((Object) any);
            result = "serialized";
        }};

        kafkaPublisher.sendMessageToQueue(message, "domibus.internal.send.queue");

        new Verifications() {{
            Object payload;
            objectMapper.writeValueAsString(payload = withCapture());
            times = 1;

            KafkaQueueMessage kafkaQueueMessage = (KafkaQueueMessage) payload;
            assertEquals(KafkaQueueMessage.MessageType.TEXT_MESSAGE, kafkaQueueMessage.getMessageType());
            assertEquals("domibus.internal.send.queue", kafkaQueueMessage.getDestination());
            assertEquals("domibus.internal.send.queue", kafkaQueueMessage.getOriginalQueue());
            assertEquals("blue", kafkaQueueMessage.getDomain());
            assertSame(message, kafkaQueueMessage.getPayload());

            kafkaTemplate.send("blue.domibus.internal.send.queue", "serialized");
            times = 1;
        }};

        assertEquals("domibus.internal.send.queue", message.getProperties().get(BrokerMessage.PROPERTY_ORIGINAL_QUEUE));
        assertEquals("blue", message.getProperties().get(MessageConstants.DOMAIN));
    }

    @Test
    void convertAndSendToQueue_wrapsObjectPayload() throws Exception {
        Map<String, String> payload = new HashMap<>();
        payload.put("id", "123");
        Domain domain = new Domain("default", "Default Domain");

        new Expectations() {{
            domainContextProvider.getCurrentDomainSafely();
            result = domain;

            kafkaTopicResolver.resolveTopic("domibus.internal.alert.queue", "default");
            result = "default.domibus.internal.alert.queue";

            objectMapper.writeValueAsString((Object) any);
            result = "serialized";
        }};

        kafkaPublisher.convertAndSendToQueue(payload, "domibus.internal.alert.queue", "alert");

        new Verifications() {{
            Object capturedPayload;
            objectMapper.writeValueAsString(capturedPayload = withCapture());
            times = 1;

            KafkaQueueMessage kafkaQueueMessage = (KafkaQueueMessage) capturedPayload;
            assertEquals(KafkaQueueMessage.MessageType.OBJECT_MESSAGE, kafkaQueueMessage.getMessageType());
            assertEquals("domibus.internal.alert.queue", kafkaQueueMessage.getDestination());
            assertEquals("domibus.internal.alert.queue", kafkaQueueMessage.getOriginalQueue());
            assertEquals("alert", kafkaQueueMessage.getSelector());
            assertEquals("default", kafkaQueueMessage.getDomain());
            assertSame(payload, kafkaQueueMessage.getPayload());
            assertEquals(payload.getClass().getName(), kafkaQueueMessage.getPayloadClass());

            kafkaTemplate.send("default.domibus.internal.alert.queue", "serialized");
            times = 1;
        }};
    }

    @Test
    void sendMapMessageToQueue_usesDestinationAsProvided() throws Exception {
        BrokerMessage message = new BrokerMessage();

        new Expectations() {{
            domainContextProvider.getCurrentDomainSafely();
            result = null;

            kafkaTopicResolver.resolveTopic("jms/domibus.internal.pull.queue", (String) null);
            result = "domibus.internal.pull.queue";

            objectMapper.writeValueAsString((Object) any);
            result = "serialized";
        }};

        kafkaPublisher.sendMapMessageToQueue(message, "jms/domibus.internal.pull.queue");

        new Verifications() {{
            Object payload;
            objectMapper.writeValueAsString(payload = withCapture());
            times = 1;

            KafkaQueueMessage kafkaQueueMessage = (KafkaQueueMessage) payload;
            assertEquals(KafkaQueueMessage.MessageType.MAP_MESSAGE, kafkaQueueMessage.getMessageType());
            assertEquals("jms/domibus.internal.pull.queue", kafkaQueueMessage.getDestination());

            kafkaTemplate.send("domibus.internal.pull.queue", "serialized");
            times = 1;
        }};
    }
}
