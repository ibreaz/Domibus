package eu.domibus.core.kafka;

import eu.domibus.api.multitenancy.Domain;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;

/**
 * Domain-scoped Kafka listener container holder.
 */
public class DomainKafkaListenerContainer {

    private final Domain domain;
    private final String name;
    private final ConcurrentMessageListenerContainer<String, String> container;

    public DomainKafkaListenerContainer(Domain domain, String name, ConcurrentMessageListenerContainer<String, String> container) {
        this.domain = domain;
        this.name = name;
        this.container = container;
    }

    public Domain getDomain() {
        return domain;
    }

    public String getName() {
        return name;
    }

    public ConcurrentMessageListenerContainer<String, String> getContainer() {
        return container;
    }

    public void setConcurrency(int concurrency) {
        container.setConcurrency(concurrency);
    }

    public void start() {
        container.start();
    }

    public void stop() {
        container.stop();
    }

    public void destroy() {
        container.destroy();
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("name", name)
                .append("domain", domain)
                .toString();
    }
}
