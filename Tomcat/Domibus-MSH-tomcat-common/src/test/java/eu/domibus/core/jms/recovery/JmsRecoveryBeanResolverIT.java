package eu.domibus.core.jms.recovery;

import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.jms.spi.InternalJmsMessage;
import jakarta.jms.Queue;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;
import java.util.UUID;

import static eu.domibus.jms.spi.InternalJMSConstants.NOTIFY_BACKEND_QUEUE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryBeanResolverIT extends AbstractJmsRecoveryIT {

    @Autowired
    private JmsRecoveryBeanResolver jmsRecoveryBeanResolver;

    @Autowired
    private ConfigurableApplicationContext configurableApplicationContext;

    @ParameterizedTest
    @ValueSource(strings = {NOTIFY_BACKEND_QUEUE, "notifyBackendWebServiceQueue"})
    void injectedResolverRestoresConfiguredQueueAfterApplicationStartupAndPersistence(String configuredBeanName) throws Exception {
        Queue configuredQueue = configurableApplicationContext.getBean(configuredBeanName, Queue.class);
        String queueBeanName = jmsRecoveryBeanResolver.findQueueBeanName(configuredQueue);
        InternalJmsMessage message = new InternalJmsMessage();
        message.setProperty("originalQueue", configuredQueue.getQueueName());
        JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(message, configuredQueue.getQueueName(), queueBeanName);
        long batchId = jmsRecoveryPersistenceService.saveRecoveryBatch("configured-queue@domibus.eu", List.of(snapshot));

        JmsMessageSnapshot persisted = jmsRecoveryPersistenceService.deserializeSnapshots(readRecoveryBatch(batchId)).getFirst();

        assertEquals(configuredBeanName, persisted.destinationBean());
        assertSame(configuredQueue, jmsRecoveryBeanResolver.resolveQueue(persisted));
        assertEquals(configuredQueue.getQueueName(), persisted.toInternalJmsMessage().getProperty("originalQueue"));
    }

    @Test
    void equalQueuesResolveByRegisteredIdentityAndRemainDiscoverableAfterAnEarlierMiss() {
        String uniqueId = UUID.randomUUID().toString();
        String firstBeanName = "jmsRecoveryFirstQueueIT-" + uniqueId;
        String secondBeanName = "jmsRecoverySecondQueueIT-" + uniqueId;
        Queue firstQueue = new ActiveMQQueue("domibus.jms.recovery.identity.it." + uniqueId);
        Queue secondQueue = new ActiveMQQueue("domibus.jms.recovery.identity.it." + uniqueId);
        assertEquals(firstQueue, secondQueue);
        assertNotSame(firstQueue, secondQueue);
        try {
            configurableApplicationContext.getBeanFactory().registerSingleton(firstBeanName, firstQueue);
            assertEquals(firstBeanName, jmsRecoveryBeanResolver.findQueueBeanName(firstQueue));
            assertEquals(firstBeanName, jmsRecoveryBeanResolver.findQueueBeanName(firstQueue));

            assertNull(jmsRecoveryBeanResolver.findQueueBeanName(secondQueue));
            configurableApplicationContext.getBeanFactory().registerSingleton(secondBeanName, secondQueue);

            assertEquals(secondBeanName, jmsRecoveryBeanResolver.findQueueBeanName(secondQueue));
            assertEquals(firstBeanName, jmsRecoveryBeanResolver.findQueueBeanName(firstQueue));
            assertEquals(secondBeanName, jmsRecoveryBeanResolver.findQueueBeanName(secondQueue));
        } finally {
            destroySingleton(firstBeanName);
            destroySingleton(secondBeanName);
        }
    }

    @Test
    void warmedQueueRegistrationIsNotReusedAfterItsSingletonIsReplacedOrRemoved() {
        String uniqueId = UUID.randomUUID().toString();
        String beanName = "jmsRecoveryReplaceableQueueIT-" + uniqueId;
        String newBeanName = "jmsRecoveryReregisteredQueueIT-" + uniqueId;
        Queue originalQueue = new ActiveMQQueue("domibus.jms.recovery.original.it." + uniqueId);
        Queue replacementQueue = new ActiveMQQueue("domibus.jms.recovery.replacement.it." + uniqueId);
        try {
            configurableApplicationContext.getBeanFactory().registerSingleton(beanName, originalQueue);
            assertEquals(beanName, jmsRecoveryBeanResolver.findQueueBeanName(originalQueue));
            assertEquals(beanName, jmsRecoveryBeanResolver.findQueueBeanName(originalQueue));

            destroySingleton(beanName);
            configurableApplicationContext.getBeanFactory().registerSingleton(beanName, replacementQueue);

            assertNull(jmsRecoveryBeanResolver.findQueueBeanName(originalQueue));
            assertEquals(beanName, jmsRecoveryBeanResolver.findQueueBeanName(replacementQueue));
            assertEquals(beanName, jmsRecoveryBeanResolver.findQueueBeanName(replacementQueue));

            destroySingleton(beanName);

            assertNull(jmsRecoveryBeanResolver.findQueueBeanName(replacementQueue));
            configurableApplicationContext.getBeanFactory().registerSingleton(newBeanName, replacementQueue);
            assertEquals(newBeanName, jmsRecoveryBeanResolver.findQueueBeanName(replacementQueue));
        } finally {
            destroySingleton(beanName);
            destroySingleton(newBeanName);
        }
    }

    @Test
    void queueChangedToPrototypeLosesItsCachedNameAndCannotBeResolvedForReplay() {
        String uniqueId = UUID.randomUUID().toString();
        String beanName = "jmsRecoveryQueueScopeIT-" + uniqueId;
        ActiveMQQueue queue = new ActiveMQQueue("domibus.jms.recovery.scope.it." + uniqueId);
        DefaultListableBeanFactory defaultListableBeanFactory =
                (DefaultListableBeanFactory) configurableApplicationContext.getBeanFactory();
        try {
            defaultListableBeanFactory.registerSingleton(beanName, queue);
            assertEquals(beanName, jmsRecoveryBeanResolver.findQueueBeanName(queue));
            JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(new InternalJmsMessage(), queue.getPhysicalName(), beanName);

            destroySingleton(beanName);
            RootBeanDefinition rootBeanDefinition = new RootBeanDefinition(ActiveMQQueue.class, () -> queue);
            rootBeanDefinition.setScope(ConfigurableBeanFactory.SCOPE_PROTOTYPE);
            defaultListableBeanFactory.registerBeanDefinition(beanName, rootBeanDefinition);

            assertSame(queue, configurableApplicationContext.getBean(beanName));
            assertNull(jmsRecoveryBeanResolver.findQueueBeanName(queue));
            assertThrows(DomibusJMSException.class, () -> jmsRecoveryBeanResolver.resolveQueue(snapshot));
        } finally {
            if (defaultListableBeanFactory.containsBeanDefinition(beanName)) {
                defaultListableBeanFactory.removeBeanDefinition(beanName);
            }
            destroySingleton(beanName);
        }
    }

    private void destroySingleton(String beanName) {
        DefaultSingletonBeanRegistry defaultSingletonBeanRegistry =
                (DefaultSingletonBeanRegistry) configurableApplicationContext.getBeanFactory();
        defaultSingletonBeanRegistry.destroySingleton(beanName);
    }
}
