package eu.domibus.core.kafka;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_BOOTSTRAP_SERVERS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_CONSUMER_FETCH_MAX_WAIT_MS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_CONSUMER_FETCH_MIN_BYTES;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_CONSUMER_MAX_POLL_INTERVAL_MS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_CONSUMER_MAX_POLL_RECORDS;

@EnableKafka
@Configuration
public class KafkaConsumerConfig {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KafkaConsumerConfig.class);

    private final DomibusPropertyProvider domibusPropertyProvider;

    public KafkaConsumerConfig(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    @Bean
    public ConsumerFactory<String, String> consumerFactory() {
        Map<String, Object> props = new HashMap<>();
        final String kafkaServers = domibusPropertyProvider.getProperty(DOMIBUS_KAFKA_BOOTSTRAP_SERVERS);
        LOG.info("Kafka servers: " + kafkaServers);

        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaServers);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        //consumers are ready only commited messages
        props.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, domibusPropertyProvider.getIntegerProperty(DOMIBUS_KAFKA_CONSUMER_MAX_POLL_RECORDS));
        props.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, domibusPropertyProvider.getIntegerProperty(DOMIBUS_KAFKA_CONSUMER_MAX_POLL_INTERVAL_MS));
        props.put(ConsumerConfig.FETCH_MIN_BYTES_CONFIG, domibusPropertyProvider.getIntegerProperty(DOMIBUS_KAFKA_CONSUMER_FETCH_MIN_BYTES));
        props.put(ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, domibusPropertyProvider.getIntegerProperty(DOMIBUS_KAFKA_CONSUMER_FETCH_MAX_WAIT_MS));

        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory
    ) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        return factory;
    }
}
