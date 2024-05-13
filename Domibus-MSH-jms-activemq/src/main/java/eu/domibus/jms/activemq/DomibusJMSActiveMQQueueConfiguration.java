package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.InternalJMSConstants;
import eu.domibus.jms.spi.JMSDestinationHolder;
import eu.domibus.jms.spi.JMSQueueHolder;
import eu.domibus.jms.spi.JMSTopicHolder;
import org.apache.activemq.command.ActiveMQQueue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Configuration
public class DomibusJMSActiveMQQueueConfiguration {

    @Bean(InternalJMSConstants.SEND_MESSAGE_QUEUE)
    public JMSQueueHolder sendMessageQueue() {
        return new QueueHolderActiveMQ("domibus.internal.dispatch.queue");
    }

    @Bean(InternalJMSConstants.SEND_LARGE_MESSAGE_QUEUE)
    public JMSQueueHolder sendLargeMessageQueue() {
        return new QueueHolderActiveMQ("domibus.internal.largeMessage.queue");
    }

    @Bean(InternalJMSConstants.SPLIT_AND_JOIN_QUEUE)
    public JMSQueueHolder splitAndJoinQueue() {
        return new QueueHolderActiveMQ("domibus.internal.splitAndJoin.queue");
    }

    @Bean(InternalJMSConstants.PULL_MESSAGE_QUEUE)
    public JMSQueueHolder pullMessageQueue() {
        return new QueueHolderActiveMQ("domibus.internal.pull.queue");
    }

    @Bean(InternalJMSConstants.SEND_PULL_RECEIPT_QUEUE)
    public JMSQueueHolder sendPullReceiptQueue() {
        return new QueueHolderActiveMQ("domibus.internal.pull.receipt.queue");
    }

    @Bean(InternalJMSConstants.RETENTION_MESSAGE_QUEUE)
    public JMSQueueHolder retentionMessageQueue() {
        return new QueueHolderActiveMQ("domibus.internal.retentionMessage.queue");
    }

    @Bean(InternalJMSConstants.ALERT_MESSAGE_QUEUE)
    public JMSQueueHolder alertMessageQueue() {
        return new QueueHolderActiveMQ("domibus.internal.alert.queue");
    }

    @Bean(InternalJMSConstants.EARCHIVE_QUEUE)
    public ActiveMQQueue eArchiveQueue() {
        return new ActiveMQQueue("domibus.internal.earchive.queue");
    }

    @Bean(InternalJMSConstants.EARCHIVE_NOTIFICATION_QUEUE)
    public JMSQueueHolder eArchiveNotificationQueue() {
        return new QueueHolderActiveMQ("domibus.internal.earchive.notification.queue");
    }

    @Bean(InternalJMSConstants.EARCHIVE_NOTIFICATION_DLQ)
    public JMSQueueHolder eArchiveNotificationDLQ() {
        return new QueueHolderActiveMQ("domibus.internal.earchive.notification.dlq");
    }

    @Bean(InternalJMSConstants.NOTIFY_BACKEND_QUEUE)
    public JMSQueueHolder notifyBackendQueue() {
        return new QueueHolderActiveMQ("domibus.internal.notification.queue");
    }

    @Bean(InternalJMSConstants.UNKNOWN_RECEIVER_QUEUE)
    public JMSQueueHolder unknownReceiverQueue() {
        return new QueueHolderActiveMQ("domibus.internal.notification.unknown");
    }

    @Bean(InternalJMSConstants.CLUSTER_COMMAND_TOPIC)
    public JMSTopicHolder clusterCommandTopic() {
        return new TopicHolderActiveMQ("domibus.internal.command");
    }
}

