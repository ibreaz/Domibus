package eu.domibus.core.kafka;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_INSTANCE_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_KAFKA_BOOTSTRAP_SERVERS;

@Configuration
public class KafkaProducerConfig {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KafkaProducerConfig.class);

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final ServerInfoService serverInfoService;

    public KafkaProducerConfig(DomibusPropertyProvider domibusPropertyProvider,
                               ServerInfoService serverInfoService) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.serverInfoService = serverInfoService;
    }

    @Bean
    public ProducerFactory<String, String> producerFactory() {
        Map<String, Object> props = new HashMap<>();
        final String kafkaServers = domibusPropertyProvider.getProperty(DOMIBUS_KAFKA_BOOTSTRAP_SERVERS);
        LOG.info("Kafka servers: " + kafkaServers);
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);

        DefaultKafkaProducerFactory<String, String> producerFactory = new DefaultKafkaProducerFactory<>(props);
        //add the transaction prefix to synchronize transactions: first DB and then Kafka
        producerFactory.setTransactionIdPrefix(getTransactionIdPrefix());
        return producerFactory;
    }

    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> pf) {
        KafkaTemplate<String, String> kafkaTemplate = new KafkaTemplate<>(pf);
        kafkaTemplate.setAllowNonTransactional(true);
        return kafkaTemplate;
    }

    protected String getTransactionIdPrefix() {
        String instanceName = sanitizeIdentifier(domibusPropertyProvider.getProperty(DOMIBUS_INSTANCE_NAME));
        String serverName = sanitizeIdentifier(serverInfoService.getServerName());

        if (StringUtils.isAllBlank(instanceName, serverName)) {
            return "domibus-kafka-tx-";
        }
        if (StringUtils.isBlank(instanceName)) {
            return "domibus-kafka-tx-" + serverName + "-";
        }
        if (StringUtils.isBlank(serverName)) {
            return "domibus-kafka-tx-" + instanceName + "-";
        }
        return "domibus-kafka-tx-" + instanceName + "-" + serverName + "-";
    }

    protected String sanitizeIdentifier(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        return value.trim().replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
