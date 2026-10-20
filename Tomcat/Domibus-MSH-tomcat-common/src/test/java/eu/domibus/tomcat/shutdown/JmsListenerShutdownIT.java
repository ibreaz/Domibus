package eu.domibus.tomcat.shutdown;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import eu.domibus.core.shutdown.DomibusShutdownService;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import jakarta.jms.TextMessage;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.Destination;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.mock.env.MockEnvironment;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.exceptions.DomibusCoreErrorCode.DOM_001;
import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the shutdown grace period with a real Spring listener and the shared integration-test broker.
 * Only the owned listener is visible to the isolated shutdown coordinator.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsListenerShutdownIT extends AbstractTomcatTestIT {

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Autowired
    private BrokerService brokerService;

    private final CountDownLatch listenerEntered = new CountDownLatch(1);

    private final CountDownLatch releaseListener = new CountDownLatch(1);

    private final CountDownLatch listenerInterrupted = new CountDownLatch(1);

    private final CountDownLatch listenerFinished = new CountDownLatch(1);

    private final AtomicReference<String> processedPayload = new AtomicReference<>();

    private final AtomicReference<Throwable> listenerFailure = new AtomicReference<>();

    private ActiveMQQueue activeMQQueue;

    private Destination destination;

    private DefaultMessageListenerContainer defaultMessageListenerContainer;

    private GenericApplicationContext genericApplicationContext;

    private DomibusShutdownService domibusShutdownService;

    private DomibusShutdownCoordinator domibusShutdownCoordinator;

    @BeforeEach
    void startOwnedListener() throws Exception {
        String queueName = "domibus.jms.shutdown.it." + UUID.randomUUID();
        activeMQQueue = new ActiveMQQueue(queueName);
        // The application user can consume predeclared queues, but cannot create them.
        destination = brokerService.getDestination(activeMQQueue);

        defaultMessageListenerContainer = new DefaultMessageListenerContainer();
        defaultMessageListenerContainer.setConnectionFactory(connectionFactory);
        defaultMessageListenerContainer.setDestination(activeMQQueue);
        defaultMessageListenerContainer.setSessionTransacted(true);
        defaultMessageListenerContainer.setAutoStartup(false);
        defaultMessageListenerContainer.setMessageListener((MessageListener) this::processMessage);
        defaultMessageListenerContainer.setErrorHandler(listenerFailure::set);
        defaultMessageListenerContainer.afterPropertiesSet();

        // No parent context: the coordinator must never discover the shared application's resources.
        genericApplicationContext = new GenericApplicationContext();
        genericApplicationContext.getBeanFactory().registerSingleton("shutdownTestListener", defaultMessageListenerContainer);
        genericApplicationContext.refresh();
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", "15")
                .withProperty("domibus.shutdown.grace.period", "5");
        domibusShutdownService = new DomibusShutdownService(mockEnvironment);
        domibusShutdownCoordinator = new DomibusShutdownCoordinator(genericApplicationContext, domibusShutdownService);
        defaultMessageListenerContainer.start();
    }

    @AfterEach
    void removeOwnedResources() throws Exception {
        releaseListener.countDown();
        if (domibusShutdownService != null && domibusShutdownService.isStopping()) {
            domibusShutdownCoordinator.prepareShutdownWithinDeadline();
        }
        try {
            if (defaultMessageListenerContainer != null) {
                FutureTask<Void> listenerShutdown = new FutureTask<>(defaultMessageListenerContainer::shutdown, null);
                Thread cleanupThread = new Thread(listenerShutdown, "jms-shutdown-it-cleanup");
                cleanupThread.setDaemon(true);
                cleanupThread.start();
                listenerShutdown.get(5, TimeUnit.SECONDS);
            }
        } finally {
            if (genericApplicationContext != null) {
                genericApplicationContext.close();
            }
            if (destination != null) {
                // Broker-side removal is asynchronous; do not forcibly remove a leaked consumer.
                await().atMost(5, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                        .until(() -> destination.getConsumers().isEmpty());
                brokerService.removeDestination(activeMQQueue);
            }
        }
    }

    @Test
    void acceptedJmsMessageCompletesWithoutInterruptionDuringGrace() throws Exception {
        JmsTemplate jmsTemplate = new JmsTemplate(connectionFactory);
        jmsTemplate.convertAndSend(activeMQQueue, "accepted before shutdown");
        boolean messageReceived = listenerEntered.await(5, TimeUnit.SECONDS);
        assertTrue(messageReceived, "The message must be executing before shutdown starts");

        domibusShutdownCoordinator.beginShutdown();
        await().atMost(2, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                .until(() -> !defaultMessageListenerContainer.isRunning());

        // DMLC.shutdown() interrupts an active listener after its default 1000ms receive timeout.
        // Keep processing beyond that threshold, while the five-second grace period is still active.
        boolean interruptedDuringGrace = listenerInterrupted.await(1500, TimeUnit.MILLISECONDS);
        assertFalse(interruptedDuringGrace, "Stopping intake must not interrupt accepted JMS work during grace");
        assertTrue(domibusShutdownService.gracePeriodRemainingMillis() > 0,
                "The interruption check must finish before the grace period expires");
        releaseListener.countDown();

        boolean messageFinished = listenerFinished.await(5, TimeUnit.SECONDS);
        assertTrue(messageFinished, "Accepted JMS work must finish after it is released");
        boolean shutdownPrepared = domibusShutdownCoordinator.prepareShutdownWithinDeadline();
        assertTrue(shutdownPrepared);
        assertEquals(DomibusShutdownCoordinator.Outcome.COMPLETED, domibusShutdownCoordinator.getOutcome());
        assertFalse(defaultMessageListenerContainer.isActive());
        assertNull(listenerFailure.get(), "The listener must complete without rolling back its transaction");
        assertEquals("accepted before shutdown", processedPayload.get());
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertEquals(1, destination.getDestinationStatistics().getDequeues().getCount(),
                    "The broker must acknowledge the committed consumption");
            assertEquals(0, destination.getDestinationStatistics().getMessages().getCount());
        });
    }

    private void processMessage(Message message) {
        listenerEntered.countDown();
        try {
            boolean released = releaseListener.await(20, TimeUnit.SECONDS);
            if (!released) {
                throw new DomibusCoreException("Timed out waiting to release the shutdown test listener");
            }
            String payload = ((TextMessage) message).getText();
            processedPayload.set(payload);
        } catch (InterruptedException ex) {
            listenerInterrupted.countDown();
            Thread.currentThread().interrupt();
            throw new DomibusCoreException(DOM_001, "Shutdown interrupted the accepted JMS message", ex);
        } catch (JMSException ex) {
            throw new DomibusCoreException(DOM_001, "Could not read the shutdown test message", ex);
        } finally {
            listenerFinished.countDown();
        }
    }
}
