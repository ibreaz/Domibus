package eu.domibus.jms.weblogic;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.jms.spi.InternalJMSConstants;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.jms.support.destination.JndiDestinationResolver;
import org.springframework.jndi.JndiObjectFactoryBean;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Queue;
import jakarta.jms.Topic;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CACHING_CONNECTION_FACTORY;
import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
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
import static eu.domibus.jms.spi.InternalJMSConstants.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Configuration
public class DomibusJMSWebLogicQueueConfiguration {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(DomibusJMSWebLogicQueueConfiguration.class);

    @Bean(DOMIBUS_JMS_CACHING_CONNECTION_FACTORY)
    public ConnectionFactory cachingConnectionFactory(@Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY) ConnectionFactory weblogicConnectionFactory,
                                               DomibusPropertyProvider domibusPropertyProvider) {
        CachingConnectionFactory cachingConnectionFactory = new CachingConnectionFactory();
        Integer sessionCacheSize = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_CONNECTION_FACTORY_SESSION_CACHE_SIZE);
        LOGGER.debug("Using session cache size for connection factory [{}]", sessionCacheSize);
        cachingConnectionFactory.setSessionCacheSize(sessionCacheSize);
        cachingConnectionFactory.setTargetConnectionFactory(weblogicConnectionFactory);
        cachingConnectionFactory.setCacheConsumers(false);

        return cachingConnectionFactory;
    }

    @Bean(DOMIBUS_JMS_CONNECTION_FACTORY)
    public JndiObjectFactoryBean connectionFactory() {
        JndiObjectFactoryBean jndiObjectFactoryBean = new JndiObjectFactoryBean();
        jndiObjectFactoryBean.setJndiName("jms/ConnectionFactory");
        jndiObjectFactoryBean.setLookupOnStartup(false);
        jndiObjectFactoryBean.setExpectedType(ConnectionFactory.class);
        return jndiObjectFactoryBean;
    }

    @Bean(InternalJMSConstants.SEND_MESSAGE_QUEUE)
    public JndiObjectFactoryBean sendMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_DISPATCH), Queue.class);
    }

    @Bean(SEND_LARGE_MESSAGE_QUEUE)
    public JndiObjectFactoryBean sendLargeMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_LARGE_MESSAGE), Queue.class);
    }

    @Bean(SPLIT_AND_JOIN_QUEUE)
    public JndiObjectFactoryBean splitAndJoinQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_SPLIT_AND_JOIN), Queue.class);
    }

    @Bean(PULL_MESSAGE_QUEUE)
    public JndiObjectFactoryBean pullMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_PULL), Queue.class);
    }

    @Bean(SEND_PULL_RECEIPT_QUEUE)
    public JndiObjectFactoryBean sendPullReceiptQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_PULL_RECEIPT), Queue.class);
    }

    @Bean(RETENTION_MESSAGE_QUEUE)
    public JndiObjectFactoryBean retentionMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_RETENTION), Queue.class);
    }

    @Bean(ALERT_MESSAGE_QUEUE)
    public JndiObjectFactoryBean alertMessageQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_ALERT), Queue.class);
    }

    @Bean(EARCHIVE_QUEUE)
    public JndiObjectFactoryBean eArchiveQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE), Queue.class);
    }

    @Bean(EARCHIVE_NOTIFICATION_QUEUE)
    public JndiObjectFactoryBean eArchiveNotificationQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION), Queue.class);
    }

    @Bean(EARCHIVE_NOTIFICATION_DLQ)
    public JndiObjectFactoryBean eArchiveNotificationDLQ(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION_DLQ), Queue.class);
    }

    @Bean(NOTIFY_BACKEND_QUEUE)
    public JndiObjectFactoryBean notifyBackendQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_NOTIFICATION_BACKEND), Queue.class);
    }

    @Bean(UNKNOWN_RECEIVER_QUEUE)
    public JndiObjectFactoryBean unknownReceiverQueue(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_QUEUE_NOTIFICATION_UNKNOWN), Queue.class);
    }

    @Bean(CLUSTER_COMMAND_TOPIC)
    public JndiObjectFactoryBean clusterCommandTopic(DomibusPropertyProvider domibusPropertyProvider) {
        return getDestinationBean(domibusPropertyProvider.getProperty(DOMIBUS_JMS_TOPIC_INTERNAL_COMMAND), Topic.class);
    }

    @Bean("internalDestinationResolver")
    public JndiDestinationResolver internalDestinationResolver() {
        JndiDestinationResolver result = new JndiDestinationResolver();
        result.setCache(true);
        result.setFallbackToDynamicDestination(false);
        return result;
    }

    protected JndiObjectFactoryBean getDestinationBean(String jndiName, Class<?> expectedType) {
        JndiObjectFactoryBean jndiObjectFactoryBean = new JndiObjectFactoryBean();
        jndiObjectFactoryBean.setJndiName(jndiName);
        jndiObjectFactoryBean.setExpectedType(expectedType);
        return jndiObjectFactoryBean;
    }
}
