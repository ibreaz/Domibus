package eu.domibus.core.kafka;

import eu.domibus.api.multitenancy.Domain;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KafkaTopicResolverTest {

    private final KafkaTopicResolver kafkaTopicResolver = new KafkaTopicResolver();

    @Test
    void resolveTopic_prependsDomainPrefix() {
        assertEquals("blue.domibus.internal.dispatch.queue",
                kafkaTopicResolver.resolveTopic("domibus.internal.dispatch.queue", "blue"));
    }

    @Test
    void resolveTopic_stripsJmsPrefix() {
        assertEquals("blue.domibus.internal.dispatch.queue",
                kafkaTopicResolver.resolveTopic("jms/domibus.internal.dispatch.queue", new Domain("blue", "Blue")));
    }

    @Test
    void resolveTopic_returnsBaseTopicWhenDomainMissing() {
        assertEquals("domibus.internal.dispatch.queue",
                kafkaTopicResolver.resolveTopic("jms/domibus.internal.dispatch.queue", (String) null));
    }
}
