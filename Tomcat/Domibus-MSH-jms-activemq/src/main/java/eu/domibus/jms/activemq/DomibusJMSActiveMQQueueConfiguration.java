package eu.domibus.jms.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.jms.spi.InternalJMSConstants;
import org.apache.activemq.command.ActiveMQQueue;
import org.apache.activemq.command.ActiveMQTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_ALERT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_DISPATCH;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_EARCHIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION_DLQ;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_LARGE_MESSAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_NOTIFICATION_BACKEND;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_NOTIFICATION_UNKNOWN;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_PULL;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_PULL_RECEIPT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_RETENTION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_QUEUE_SPLIT_AND_JOIN;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_TOPIC_INTERNAL_COMMAND;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Configuration
public class DomibusJMSActiveMQQueueConfiguration {

    @Bean(InternalJMSConstants.SEND_MESSAGE_QUEUE)
    public ActiveMQQueue sendMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_DISPATCH));
    }

    @Bean(InternalJMSConstants.SEND_LARGE_MESSAGE_QUEUE)
    public ActiveMQQueue sendLargeMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_LARGE_MESSAGE));
    }

    @Bean(InternalJMSConstants.SPLIT_AND_JOIN_QUEUE)
    public ActiveMQQueue splitAndJoinQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_SPLIT_AND_JOIN));
    }

    @Bean(InternalJMSConstants.PULL_MESSAGE_QUEUE)
    public ActiveMQQueue pullMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_PULL));
    }

    @Bean(InternalJMSConstants.SEND_PULL_RECEIPT_QUEUE)
    public ActiveMQQueue sendPullReceiptQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_PULL_RECEIPT));
    }

    @Bean(InternalJMSConstants.RETENTION_MESSAGE_QUEUE)
    public ActiveMQQueue retentionMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_RETENTION));
    }

    @Bean(InternalJMSConstants.ALERT_MESSAGE_QUEUE)
    public ActiveMQQueue alertMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_ALERT));
    }

    @Bean(InternalJMSConstants.EARCHIVE_QUEUE)
    public ActiveMQQueue eArchiveQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE));
    }

    @Bean(InternalJMSConstants.EARCHIVE_NOTIFICATION_QUEUE)
    public ActiveMQQueue eArchiveNotificationQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION));
    }

    @Bean(InternalJMSConstants.EARCHIVE_NOTIFICATION_DLQ)
    public ActiveMQQueue eArchiveNotificationDLQ(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION_DLQ));
    }

    @Bean(InternalJMSConstants.NOTIFY_BACKEND_QUEUE)
    public ActiveMQQueue notifyBackendQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_NOTIFICATION_BACKEND));
    }

    @Bean(InternalJMSConstants.UNKNOWN_RECEIVER_QUEUE)
    public ActiveMQQueue unknownReceiverQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return createQueue(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_NOTIFICATION_UNKNOWN));
    }

    @Bean(InternalJMSConstants.CLUSTER_COMMAND_TOPIC)
    public ActiveMQTopic clusterCommandTopic(DomibusPropertyProvider domibusPropertyProvider) {
        return createTopic(domibusPropertyProvider.getProperty(DOMIBUS_JMS_TOPIC_INTERNAL_COMMAND));
    }

    protected ActiveMQQueue createQueue(String destination) {
        return new ActiveMQQueue(destination);
    }

    protected ActiveMQTopic createTopic(String destination) {
        return new ActiveMQTopic(destination);
    }
}
