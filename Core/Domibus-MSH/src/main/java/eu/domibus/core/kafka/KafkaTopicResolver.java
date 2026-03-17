package eu.domibus.core.kafka;

import eu.domibus.api.multitenancy.Domain;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

/**
 * Resolves Kafka topic names from logical Domibus queue destinations.
 */
@Service
public class KafkaTopicResolver {

    static final String DOMAIN_TOPIC_SEPARATOR = ".";

    public String resolveTopic(String destination, Domain domain) {
        return resolveTopic(destination, domain == null ? null : domain.getCode());
    }

    public String resolveTopic(String destination, String domainCode) {
        String baseTopic = resolveBaseTopic(destination);
        if (StringUtils.isBlank(domainCode)) {
            return baseTopic;
        }
        return domainCode + DOMAIN_TOPIC_SEPARATOR + baseTopic;
    }

    protected String resolveBaseTopic(String destination) {
        String topicName = StringUtils.substringAfterLast(StringUtils.defaultString(destination), "/");
        return StringUtils.defaultIfBlank(topicName, destination);
    }
}
