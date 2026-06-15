package eu.domibus.core.jms;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ASYNC_QUEUE_PUBLISHER_TYPE;

@Service
public class AsyncQueuePublisherTypeProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AsyncQueuePublisherTypeProvider.class);

    private final DomibusPropertyProvider domibusPropertyProvider;

    public AsyncQueuePublisherTypeProvider(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public boolean isKafkaQueuePublisher() {
        return getQueuePublisherType() == QueuePublisherType.KAFKA;
    }

    public QueuePublisherType getQueuePublisherType() {
        String propertyValue = StringUtils.defaultIfBlank(
                domibusPropertyProvider.getProperty(DOMIBUS_ASYNC_QUEUE_PUBLISHER_TYPE),
                QueuePublisherType.JMS.name()
        );
        LOG.info("Asynchronous queue publisher type: " + propertyValue);

        try {
            return QueuePublisherType.valueOf(StringUtils.upperCase(propertyValue));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported async queue publisher type [" + propertyValue + "]", e);
        }
    }

    public enum QueuePublisherType {
        JMS,
        KAFKA
    }
}
