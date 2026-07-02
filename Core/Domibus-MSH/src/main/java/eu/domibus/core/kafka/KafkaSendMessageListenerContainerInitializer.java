package eu.domibus.core.kafka;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainsAware;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.earchive.listener.EArchiveListener;
import eu.domibus.core.earchive.listener.EArchiveNotificationDlqListener;
import eu.domibus.core.earchive.listener.EArchiveNotificationListener;
import eu.domibus.core.ebms3.sender.MessageSenderListener;
import eu.domibus.core.jms.AsyncQueuePublisherTypeProvider;
import eu.domibus.core.jms.multitenancy.MessageListenerContainerConfiguration;
import eu.domibus.core.message.BrokerMessageListener;
import eu.domibus.core.message.notification.NotificationListener;
import eu.domibus.core.message.pull.PullReceiptListener;
import eu.domibus.core.message.pull.PullRequestSender;
import eu.domibus.core.message.retention.RetentionListener;
import eu.domibus.core.message.splitandjoin.SplitAndJoinListener;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Creates domain-scoped Kafka listeners for the internal async queues when Kafka is used as transport.
 */
@Service
public class KafkaSendMessageListenerContainerInitializer implements DomainsAware {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KafkaSendMessageListenerContainerInitializer.class);

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final DomainService domainService;
    private final ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory;
    private final MessageSenderListener messageSenderListener;
    private final KafkaBrokerMessageListenerAdapter kafkaBrokerMessageListenerAdapter;
    private final KafkaTopicResolver kafkaTopicResolver;
    private final AsyncQueuePublisherTypeProvider asyncQueuePublisherTypeProvider;
    private final SplitAndJoinListener splitAndJoinListener;
    private final PullReceiptListener pullReceiptListener;
    private final PullRequestSender pullMessageListener;
    private final EArchiveListener eArchiveListener;
    private final EArchiveNotificationListener eArchiveNotificationListener;
    private final EArchiveNotificationDlqListener eArchiveNotificationDlqListener;
    private final RetentionListener retentionListener;
    private final NotificationListener notificationListener;

    private final List<DomainKafkaListenerContainer> instances = new ArrayList<>();

    public KafkaSendMessageListenerContainerInitializer(DomibusPropertyProvider domibusPropertyProvider,
                                                        DomainService domainService,
                                                        ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory,
                                                        MessageSenderListener messageSenderListener,
                                                        KafkaBrokerMessageListenerAdapter kafkaBrokerMessageListenerAdapter,
                                                        KafkaTopicResolver kafkaTopicResolver,
                                                        AsyncQueuePublisherTypeProvider asyncQueuePublisherTypeProvider,
                                                        SplitAndJoinListener splitAndJoinListener,
                                                        PullReceiptListener pullReceiptListener,
                                                        PullRequestSender pullMessageListener,
                                                        EArchiveListener eArchiveListener,
                                                        EArchiveNotificationListener eArchiveNotificationListener,
                                                        EArchiveNotificationDlqListener eArchiveNotificationDlqListener,
                                                        RetentionListener retentionListener,
                                                        NotificationListener notificationListener) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainService = domainService;
        this.kafkaListenerContainerFactory = kafkaListenerContainerFactory;
        this.messageSenderListener = messageSenderListener;
        this.kafkaBrokerMessageListenerAdapter = kafkaBrokerMessageListenerAdapter;
        this.kafkaTopicResolver = kafkaTopicResolver;
        this.asyncQueuePublisherTypeProvider = asyncQueuePublisherTypeProvider;
        this.splitAndJoinListener = splitAndJoinListener;
        this.pullReceiptListener = pullReceiptListener;
        this.pullMessageListener = pullMessageListener;
        this.eArchiveListener = eArchiveListener;
        this.eArchiveNotificationListener = eArchiveNotificationListener;
        this.eArchiveNotificationDlqListener = eArchiveNotificationDlqListener;
        this.retentionListener = retentionListener;
        this.notificationListener = notificationListener;
    }

    public void initialize() {
        if (!asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            LOG.info("Kafka async queue publishing is disabled; skipping Kafka listener initialization");
            return;
        }

        LOG.info("Initializing Kafka async queue listener containers");
        for (Domain domain : domainService.getDomains()) {
            createInstancesFor(domain);
        }
        LOG.info("Finished initializing Kafka async queue listener containers");
    }

    @Override
    public void onDomainAdded(Domain domain) {
        if (asyncQueuePublisherTypeProvider.isKafkaQueuePublisher()) {
            createInstancesFor(domain);
        }
    }

    @Override
    public void onDomainRemoved(Domain domain) {
        stopAndRemoveInstancesFor(getInstancesByDomain(domain));
    }

    @PreDestroy
    public void destroy() {
        stop(instances);
    }

    public void setConcurrency(Domain domain, String beanName, String concurrency) {
        DomainKafkaListenerContainer instance = getInstanceByNameAndDomain(domain, getContainerName(beanName, domain));
        if (instance == null) {
            return;
        }
        final int kafkaConcurrency = getKafkaConcurrency(concurrency, getConcurrencyPropertyName(beanName));
        LOG.info("Setting Kafka concurrency to {}", kafkaConcurrency);
        instance.setConcurrency(kafkaConcurrency);
    }

    private void createInstancesFor(Domain domain) {
        createSendMessageListenerContainer(domain);
        createNotificationMessageListenerContainer(domain);
        createSendLargeMessageListenerContainer(domain);
        createSplitAndJoinListenerContainer(domain);
        createPullReceiptListenerContainer(domain);
        createPullMessageListenerContainer(domain);
        createEArchiveMessageListenerContainer(domain);
        createRetentionListenerContainer(domain);
    }

    protected void createSendMessageListenerContainer(Domain domain) {
        createKafkaListenerContainer(
                domain,
                MessageListenerContainerConfiguration.DISPATCH_CONTAINER,
                DOMIBUS_JMS_QUEUE_DISPATCH,
                DOMIBUS_DISPATCHER_CONCURENCY,
                messageSenderListener
        );
    }


    protected void createNotificationMessageListenerContainer(Domain domain) {
        createKafkaListenerContainer(
                domain,
                MessageListenerContainerConfiguration.NOTIFICATION_CONTAINER,
                DOMIBUS_INTERNAL_QUEUE,
                DOMIBUS_INTERNAL_QUEUE_CONCURENCY,
                notificationListener
        );
    }

    protected void createSendLargeMessageListenerContainer(Domain domain) {
        createKafkaListenerContainer(
                domain,
                MessageListenerContainerConfiguration.SEND_LARGE_MESSAGE_CONTAINER,
                DOMIBUS_JMS_QUEUE_LARGE_MESSAGE,
                DOMIBUS_DISPATCHER_LARGE_FILES_CONCURRENCY,
                messageSenderListener
        );
    }

    protected void createSplitAndJoinListenerContainer(Domain domain) {
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.SPLIT_AND_JOIN_CONTAINER,
                DOMIBUS_JMS_QUEUE_SPLIT_AND_JOIN,
                DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_CONCURRENCY,
                splitAndJoinListener
        );
    }

    protected void createPullReceiptListenerContainer(Domain domain) {
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.PULL_RECEIPT_CONTAINER,
                DOMIBUS_JMS_QUEUE_PULL_RECEIPT,
                DOMIBUS_PULL_RECEIPT_QUEUE_CONCURRENCY,
                pullReceiptListener
        );
    }

    protected void createPullMessageListenerContainer(Domain domain) {
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.PULL_MESSAGE_CONTAINER,
                DOMIBUS_JMS_QUEUE_PULL,
                DOMIBUS_PULL_RECEIPT_QUEUE_CONCURRENCY,
                pullMessageListener
        );
    }

    protected void createEArchiveMessageListenerContainer(Domain domain) {
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.EARCHIVE_CONTAINER,
                DOMIBUS_JMS_QUEUE_EARCHIVE,
                DOMIBUS_EARCHIVE_QUEUE_CONCURRENCY,
                eArchiveListener
        );
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.EARCHIVE_NOTIF_CONTAINER,
                DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION,
                DOMIBUS_EARCHIVE_NOTIFICATION_QUEUE_CONCURRENCY,
                eArchiveNotificationListener
        );
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.EARCHIVE_NOTIF_DLQ_CONTAINER,
                DOMIBUS_JMS_QUEUE_EARCHIVE_NOTIFICATION_DLQ,
                DOMIBUS_EARCHIVE_NOTIFICATION_DLQ_CONCURRENCY,
                eArchiveNotificationDlqListener
        );
    }

    protected void createRetentionListenerContainer(Domain domain) {
        createKafkaBrokerMessageListenerContainer(
                domain,
                MessageListenerContainerConfiguration.RETENTION_CONTAINER,
                DOMIBUS_JMS_QUEUE_RETENTION,
                DOMIBUS_RETENTION_JMS_CONCURRENCY,
                retentionListener
        );
    }

    protected void createKafkaBrokerMessageListenerContainer(Domain domain,
                                                             String beanName,
                                                             String destinationPropertyName,
                                                             String concurrencyPropertyName,
                                                             BrokerMessageListener brokerMessageListener) {
        createKafkaListenerContainer(
                domain,
                beanName,
                destinationPropertyName,
                concurrencyPropertyName,
                brokerMessageListener
        );
    }

    protected void createKafkaListenerContainer(Domain domain,
                                                String beanName,
                                                String destinationPropertyName,
                                                String concurrencyPropertyName,
                                                BrokerMessageListener brokerMessageListener) {
        String containerName = getContainerName(beanName, domain);
        if (getInstanceByNameAndDomain(domain, containerName) != null) {
            LOG.warn("Kafka listener container [{}] already exists for domain [{}]", beanName, domain);
            return;
        }

        String destination = domibusPropertyProvider.getProperty(destinationPropertyName);
        String topic = kafkaTopicResolver.resolveTopic(destination, domain);
        int concurrency = getKafkaConcurrency(domibusPropertyProvider.getProperty(domain, concurrencyPropertyName), concurrencyPropertyName);

        LOG.info("Creating Kafka listener container [{}] for domain [{}] and topic [{}]", beanName, domain, topic);

        ConcurrentMessageListenerContainer<String, String> container = kafkaListenerContainerFactory.createContainer(topic);
        container.setConcurrency(concurrency);
        container.getContainerProperties().setGroupId(getGroupId(beanName, domain));
        container.setupMessageListener((MessageListener<String, String>) consumerRecord -> kafkaBrokerMessageListenerAdapter.onMessage(consumerRecord, brokerMessageListener));

        DomainKafkaListenerContainer instance = new DomainKafkaListenerContainer(domain, containerName, container);
        instance.start();
        instances.add(instance);

        LOG.info("Kafka listener container [{}] initialized for domain [{}] and topic [{}]", beanName, domain, topic);
    }

    protected int getKafkaConcurrency(String concurrencyValue, String propertyName) {
        if (StringUtils.isBlank(concurrencyValue)) {
            throw new DomibusCoreException("Concurrency value not defined for property [" + propertyName + "]");
        }

        String trimmed = StringUtils.trim(concurrencyValue);
        String kafkaConcurrencyValue = trimmed;
        if (StringUtils.contains(trimmed, '-')) {
            kafkaConcurrencyValue = StringUtils.substringAfterLast(trimmed, "-");
            LOG.info("Using the maximum concurrency [{}] from JMS-style range [{}] for Kafka property [{}]",
                    kafkaConcurrencyValue, trimmed, propertyName);
        }

        int concurrency = NumberUtils.toInt(kafkaConcurrencyValue, -1);
        if (concurrency <= 0) {
            throw new DomibusCoreException("Invalid Kafka concurrency value [" + concurrencyValue + "] for property [" + propertyName + "]");
        }
        return concurrency;
    }

    protected String getGroupId(String beanName, Domain domain) {
        return beanName + "." + domain.getCode();
    }

    protected String getContainerName(String beanName, Domain domain) {
        return beanName + "." + domain.getCode();
    }

    protected String getConcurrencyPropertyName(String beanName) {
        switch (beanName) {
            case MessageListenerContainerConfiguration.DISPATCH_CONTAINER:
                return DOMIBUS_DISPATCHER_CONCURENCY;
            case MessageListenerContainerConfiguration.SEND_LARGE_MESSAGE_CONTAINER:
                return DOMIBUS_DISPATCHER_LARGE_FILES_CONCURRENCY;
            case MessageListenerContainerConfiguration.SPLIT_AND_JOIN_CONTAINER:
                return DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_CONCURRENCY;
            case MessageListenerContainerConfiguration.PULL_RECEIPT_CONTAINER:
                return DOMIBUS_PULL_RECEIPT_QUEUE_CONCURRENCY;
            case MessageListenerContainerConfiguration.PULL_MESSAGE_CONTAINER:
                return DOMIBUS_PULL_QUEUE_CONCURENCY;
            case MessageListenerContainerConfiguration.EARCHIVE_CONTAINER:
                return DOMIBUS_EARCHIVE_QUEUE_CONCURRENCY;
            case MessageListenerContainerConfiguration.EARCHIVE_NOTIF_CONTAINER:
                return DOMIBUS_EARCHIVE_NOTIFICATION_QUEUE_CONCURRENCY;
            case MessageListenerContainerConfiguration.EARCHIVE_NOTIF_DLQ_CONTAINER:
                return DOMIBUS_EARCHIVE_NOTIFICATION_DLQ_CONCURRENCY;
            case MessageListenerContainerConfiguration.RETENTION_CONTAINER:
                return DOMIBUS_RETENTION_JMS_CONCURRENCY;
            case MessageListenerContainerConfiguration.NOTIFICATION_CONTAINER:
                return DOMIBUS_INTERNAL_QUEUE_CONCURENCY;
            default:
                throw new IllegalArgumentException("Unknown Kafka listener container bean name [" + beanName + "]");
        }
    }

    private DomainKafkaListenerContainer getInstanceByNameAndDomain(Domain domain, String beanName) {
        return instances.stream()
                .filter(instance -> domain.equals(instance.getDomain()))
                .filter(instance -> beanName.equals(instance.getName()))
                .findFirst()
                .orElse(null);
    }

    private List<DomainKafkaListenerContainer> getInstancesByDomain(Domain domain) {
        return instances.stream()
                .filter(instance -> domain.equals(instance.getDomain()))
                .collect(Collectors.toList());
    }

    private void stop(List<DomainKafkaListenerContainer> containers) {
        LOG.info("Shutting down Kafka listener containers");

        containers.forEach(this::stopInstance);
        containers.forEach(this::destroyInstance);
    }

    private void stopAndRemoveInstancesFor(List<DomainKafkaListenerContainer> containers) {
        stop(containers);
        containers.forEach(instances::remove);
    }

    private void stopInstance(DomainKafkaListenerContainer instance) {
        try {
            LOG.info("Stopping Kafka listener container instance: {}", instance);
            instance.stop();
        } catch (Exception e) {
            LOG.error("Error while stopping Kafka listener container", e);
        }
    }

    private void destroyInstance(DomainKafkaListenerContainer instance) {
        try {
            LOG.info("Destroying Kafka listener container instance: {}", instance);
            instance.destroy();
        } catch (Exception e) {
            LOG.error("Error while destroying Kafka listener container", e);
        }
    }
}
