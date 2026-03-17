package eu.domibus.core.jms;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.core.kafka.KafkaPublisher;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.Verifications;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(JMockitExtension.class)
class QueueMessagePublisherImplTest {

    @Tested
    QueueMessagePublisherImpl queueMessagePublisher;

    @Injectable
    JMSManager jmsManager;

    @Injectable
    KafkaPublisher kafkaPublisher;

    @Injectable
    AsyncQueuePublisherTypeProvider asyncQueuePublisherTypeProvider;

    @Test
    void sendMessageToQueue_usesJms() {
        BrokerMessage message = new BrokerMessage();

        new Expectations() {{
            asyncQueuePublisherTypeProvider.isKafkaQueuePublisher();
            result = false;
        }};

        queueMessagePublisher.sendMessageToQueue(message, "domibus.internal.send.queue");

        new Verifications() {{
            jmsManager.sendMessageToQueue(message, "domibus.internal.send.queue");
            times = 1;

            kafkaPublisher.sendMessageToQueue((BrokerMessage) any, anyString);
            times = 0;
        }};
    }

    @Test
    void sendMessageToQueue_usesKafka() {
        BrokerMessage message = new BrokerMessage();

        new Expectations() {{
            asyncQueuePublisherTypeProvider.isKafkaQueuePublisher();
            result = true;
        }};

        queueMessagePublisher.sendMessageToQueue(message, "domibus.internal.send.queue");

        new Verifications() {{
            kafkaPublisher.sendMessageToQueue(message, "domibus.internal.send.queue");
            times = 1;

            jmsManager.sendMessageToQueue((BrokerMessage) any, anyString);
            times = 0;
        }};
    }

    @Test
    void convertAndSendToQueue_usesKafka() {
        Object payload = new Object();

        new Expectations() {{
            asyncQueuePublisherTypeProvider.isKafkaQueuePublisher();
            result = true;
        }};

        queueMessagePublisher.convertAndSendToQueue(payload, "domibus.internal.alert.queue", "alert");

        new Verifications() {{
            kafkaPublisher.convertAndSendToQueue(payload, "domibus.internal.alert.queue", "alert");
            times = 1;
        }};
    }

    @Test
    void sendMapMessageToQueue_usesDestinationAsProvidedForKafka() {
        BrokerMessage message = new BrokerMessage();

        new Expectations() {{
            asyncQueuePublisherTypeProvider.isKafkaQueuePublisher();
            result = true;
        }};

        queueMessagePublisher.sendMapMessageToQueue(message, "jms/domibus.internal.pull.queue");

        new Verifications() {{
            kafkaPublisher.sendMapMessageToQueue(message, "jms/domibus.internal.pull.queue");
            times = 1;
        }};
    }
}
