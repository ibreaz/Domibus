package eu.domibus.tomcat.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.jms.activemq.EmbeddedDomibusBrokerFactoryBean;
import eu.domibus.jms.activemq.DomibusJMSActiveMQQueueConfiguration;
import jakarta.jms.*;
import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.ScheduledMessage;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.BrokerFilter;
import org.apache.activemq.broker.ConsumerBrokerExchange;
import org.apache.activemq.broker.MutableBrokerFilter;
import org.apache.activemq.broker.region.BaseDestination;
import org.apache.activemq.broker.jmx.BrokerViewMBean;
import org.apache.activemq.command.ActiveMQQueue;
import org.apache.activemq.command.MessageAck;
import org.apache.activemq.command.MessageDispatch;
import org.apache.activemq.transport.DefaultTransportListener;
import org.apache.activemq.transport.TransportListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.mock.env.MockEnvironment;

import javax.management.MBeanServerInvocationHandler;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.jms.spi.InternalJMSConstants.PROP_MAX_BROWSE_SIZE;
import static eu.domibus.jms.spi.InternalJMSConstants.SEND_MESSAGE_QUEUE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Real brokers using the shipped XML and Spring factory; no Domibus database/application server is needed.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Timeout(75)
class EmbeddedActiveMQHATest {

    @TempDir
    Path directory;

    private final List<AnnotationConfigApplicationContext> contexts = new ArrayList<>();

    @AfterEach
    void stopBrokers() {
        // Stop standby first, so it cannot acquire the store during cleanup.
        for (int index = contexts.size() - 1; index >= 0; index--) {
            contexts.get(index).close();
        }
    }

    @Test
    void standbyStartsWithoutBlockingAndTakesOverPersistentAndScheduledMessages() throws Exception {
        int firstPort = port();
        int secondPort = port();
        while (secondPort == firstPort) {
            secondPort = port();
        }
        String clientUrl = "failover:(tcp://localhost:" + firstPort + ",tcp://localhost:" + secondPort
                + ")?randomize=false&initialReconnectDelay=50&maxReconnectDelay=200&timeout=20000";
        Map<String, Object> sharedClientSettings = Map.of(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, clientUrl);
        AnnotationConfigApplicationContext first = context("node1", firstPort, port(), true, sharedClientSettings);
        BrokerService master = first.getBean(BrokerService.class);
        assertTrue(master.waitUntilStarted(15000));
        assertFalse(master.isUseShutdownHook(), "The broker must remain owned by Spring until Domibus drains accepted work");

        int standbyJmxPort = port();
        AnnotationConfigApplicationContext second = context("node2", secondPort, standbyJmxPort, true, sharedClientSettings);
        BrokerService standby = second.getBean(BrokerService.class);
        assertFalse(standby.waitUntilStarted(300));
        assertFalse(standby.isUseShutdownHook(), "A standby must not install an independent JVM shutdown hook after promotion");
        assertNotEquals(master.getBrokerName(), standby.getBrokerName());
        assertNotEquals(master.getTmpDataDirectory(), standby.getTmpDataDirectory());
        assertEquals(master.getPersistenceAdapter().getDirectory(), standby.getPersistenceAdapter().getDirectory());
        assertEquals(master.getDataDirectoryFile(), standby.getDataDirectoryFile());
        assertEquals(directory.resolve("shared/kahadb").toFile(), master.getPersistenceAdapter().getDirectory());
        assertEquals(directory.resolve("shared/data/scheduler").toFile(), master.getSchedulerDirectoryFile());
        assertEquals(master.getSchedulerDirectoryFile(), standby.getSchedulerDirectoryFile());

        ActiveMQConnectionFactory clients = new ActiveMQConnectionFactory("domibus", "test-password", clientUrl);
        clients.setConnectResponseTimeout(20000);
        clients.setCloseTimeout(1000);
        // Reuse the SAME client connection after takeover to exercise the failover transport.
        try (Connection connection = clients.createConnection()) {
            connection.start();
            try (Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE)) {
                Queue queue = session.createQueue("domibus.internal.dispatch.queue");
                try (MessageProducer producer = session.createProducer(queue)) {
                    producer.setDeliveryMode(DeliveryMode.PERSISTENT);
                    producer.send(session.createTextMessage("persisted before failover"));
                    TextMessage scheduled = session.createTextMessage("scheduled before failover");
                    scheduled.setLongProperty(ScheduledMessage.AMQ_SCHEDULED_DELAY, 15000);
                    producer.send(scheduled);
                }
                first.close();
                assertTrue(standby.waitUntilStarted(30000), "Standby must acquire the released shared-store lock");
                assertEquals(1234, standby.getDestination(new ActiveMQQueue("domibus.internal.dispatch.queue")).getMaxBrowsePageSize());
                assertEquals(1234, standby.getDestination(new ActiveMQQueue("domibus.internal.earchive.notification.queue")).getMaxBrowsePageSize());
                try (MessageConsumer consumer = session.createConsumer(queue)) {
                    assertEquals("persisted before failover", text(consumer.receive(15000)));
                    assertEquals("scheduled before failover", text(consumer.receive(25000)));
                }
            }
        }

        // The promoted broker exposes its own name and queue inventory over the configured remote JMX endpoint.
        try (JMXConnector jmx = JMXConnectorFactory.connect(new JMXServiceURL(
                "service:jmx:rmi:///jndi/rmi://localhost:" + standbyJmxPort + "/jmxrmi"))) {
            BrokerViewMBean view = MBeanServerInvocationHandler.newProxyInstance(jmx.getMBeanServerConnection(),
                    standby.getBrokerObjectName(), BrokerViewMBean.class, true);
            assertFalse(view.isSlave());
            assertEquals("domibus-amq-node2", view.getBrokerName());
            assertTrue(view.getQueues().length > 0);
        }

        // Restarting the former master must not pre-empt the new master, and closing a waiting standby must return.
        AnnotationConfigApplicationContext rejoined = context("node1", firstPort, port(), true, sharedClientSettings);
        BrokerService oldMaster = rejoined.getBean(BrokerService.class);
        assertFalse(oldMaster.waitUntilStarted(300));
        assertTimeoutPreemptively(Duration.ofSeconds(15), rejoined::close);
        assertTrue(oldMaster.isStopped());
        assertTrue(standby.isStarted());
    }

    @Test
    @Timeout(120)
    void successfulTransactedSendsSurviveMasterStopDuringFailover() throws Exception {
        int firstPort = port();
        int secondPort = port();
        while (secondPort == firstPort) secondPort = port();
        String wireOptions = "?wireFormat.maxInactivityDurationInitalDelay=10000&wireFormat.maxInactivityDuration=10000";
        String clientUrl = "failover:(tcp://127.0.0.1:" + firstPort + wireOptions
                + ",tcp://127.0.0.1:" + secondPort + wireOptions + ")?randomize=false&maxReconnectAttempts=-1";
        Map<String, Object> properties = Map.of(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, clientUrl);
        int masterJmxPort = port();
        AnnotationConfigApplicationContext first = context("node1", firstPort, masterJmxPort, true, properties);
        BrokerService master = first.getBean(BrokerService.class);
        boolean masterStarted = master.waitUntilStarted(15000);
        assertTrue(masterStarted);
        int standbyJmxPort = port();
        AnnotationConfigApplicationContext second = context("node2", secondPort, standbyJmxPort, true, properties);
        BrokerService standby = second.getBean(BrokerService.class);
        boolean standbyStartedEarly = standby.waitUntilStarted(300);
        assertFalse(standbyStartedEarly);

        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch pendingSend = new CountDownLatch(1);
        CountDownLatch commitAllowed = new CountDownLatch(1);
        ActiveMQConnectionFactory activeMQConnectionFactory = new ActiveMQConnectionFactory("domibus", "test-password", clientUrl);
        activeMQConnectionFactory.getRedeliveryPolicy().setMaximumRedeliveries(0);
        TransportListener transportListener = new TransportListener() {
            @Override public void onCommand(Object command) { }
            @Override public void onException(IOException error) { }
            @Override public void transportInterupted() { interrupted.countDown(); }
            @Override public void transportResumed() { }
        };
        activeMQConnectionFactory.setTransportListener(transportListener);
        CachingConnectionFactory cachingConnectionFactory = new CachingConnectionFactory(activeMQConnectionFactory);
        cachingConnectionFactory.setCacheConsumers(false);
        Set<String> committed = ConcurrentHashMap.newKeySet();
        Map<String, String> ambiguous = new ConcurrentHashMap<>();
        ExecutorService executorService = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "transacted-failover-test");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Future<?> sending = executorService.submit(() -> {
                try (Connection connection = cachingConnectionFactory.createConnection();
                     Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
                     MessageProducer producer = createDispatchProducer(session)) {
                    producer.setDeliveryMode(DeliveryMode.PERSISTENT);
                    for (int index = 0; index < 21; index++) {
                        String id = "transacted-failover-" + index;
                        try {
                            TextMessage message = session.createTextMessage(id);
                            message.setStringProperty("VALIDATION_ID", id);
                            producer.send(message);
                            if (index == 1) {
                                // Keep an open transaction while the original transport is lost.
                                pendingSend.countDown();
                                boolean commitReleased = commitAllowed.await(30, TimeUnit.SECONDS);
                                assertTrue(commitReleased);
                            }
                            session.commit();
                            committed.add(id);
                        } catch (JMSException failure) {
                            // An exception is not a reported commit success; never retry an uncertain send here.
                            ambiguous.put(id, failure.getClass().getSimpleName());
                            session.rollback();
                        }
                    }
                }
                return null;
            });
            boolean pendingSendStarted = pendingSend.await(10, TimeUnit.SECONDS);
            assertTrue(pendingSendStarted);
            Future<?> stopping = executorService.submit(first::close);
            boolean transportInterrupted = interrupted.await(15, TimeUnit.SECONDS);
            assertTrue(transportInterrupted, "The pending transaction must cross a real transport failure");
            commitAllowed.countDown();
            boolean standbyStarted = standby.waitUntilStarted(30000);
            assertTrue(standbyStarted);
            sending.get(45, TimeUnit.SECONDS);
            stopping.get(15, TimeUnit.SECONDS);
            assertTrue(committed.size() > 1, "Committed sending must resume after promotion");

            // No consumer ran during failover: rollback/redelivery/DLQ handling cannot hide a producer loss.
            Map<String, Integer> received = new HashMap<>();
            try (Connection connection = activeMQConnectionFactory.createConnection();
                 Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
                 MessageConsumer consumer = createDispatchConsumer(session)) {
                connection.start();
                Message message;
                while ((message = consumer.receive(1000)) != null) {
                    String validationId = message.getStringProperty("VALIDATION_ID");
                    received.merge(validationId, 1, Integer::sum);
                }
            }
            System.out.println("Transacted failover evidence: committed=" + committed.size()
                    + ", ambiguous=" + ambiguous + ", received=" + received);
            for (String id : committed) assertEquals(1, received.getOrDefault(id, 0), "Lost or duplicated successful commit: " + id);
            for (Integer count : received.values()) assertEquals(1, count, "A transaction was replayed more than once");
            Set<String> attempted = new HashSet<>(committed);
            attempted.addAll(ambiguous.keySet());
            assertEquals(21, attempted.size());
            assertTrue(attempted.containsAll(received.keySet()));
        } finally {
            commitAllowed.countDown();
            cachingConnectionFactory.destroy();
            executorService.shutdownNow();
            boolean executorTerminated = executorService.awaitTermination(10, TimeUnit.SECONDS);
            assertTrue(executorTerminated);
        }
    }

    @Test
    void brokerRedeliveryIsDiscardedBeforeListenerWithPreDispatchCheck() throws Exception {
        verifyUnprocessedBrokerRedelivery(true);
    }

    @Test
    void brokerRedeliveryReachesListenerWithoutPreDispatchCheck() throws Exception {
        verifyUnprocessedBrokerRedelivery(false);
    }

    @Test
    void actualApplicationRollbackStillDiscardsWithoutPreDispatchCheck() throws Exception {
        int brokerPort = port();
        int brokerJmxPort = port();
        AnnotationConfigApplicationContext brokerContext = context("rollback", brokerPort, brokerJmxPort, false);
        BrokerService broker = brokerContext.getBean(BrokerService.class);
        List<String> poisonCauses = recordPoisonAcknowledgements(broker);
        ActiveMQConnectionFactory activeMQConnectionFactory = consumerFactory("tcp://127.0.0.1:" + brokerPort, false);
        sendPersistentMessage(activeMQConnectionFactory);
        try (Connection connection = activeMQConnectionFactory.createConnection();
             Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
             MessageConsumer consumer = createDispatchConsumer(session)) {
            connection.start();
            Message message = consumer.receive(5000);
            assertNotNull(message);
            assertFalse(message.getJMSRedelivered());
            session.rollback();
            Message redeliveredMessage = consumer.receive(1000);
            assertNull(redeliveredMessage, "Disabling the pre-dispatch check must not retry an application rollback");
            awaitCondition(() -> poisonCauses.size() == 1, "The actual rollback must still produce one poison acknowledgement");
            assertTrue(poisonCauses.get(0).startsWith("Delivery[1]"), poisonCauses.toString());
            assertDispatchAndDeadLetterQueuesEmpty(broker);
            System.out.println("Application rollback evidence: deliveries=1, poisonCauses=" + poisonCauses);
        }
    }

    private void verifyUnprocessedBrokerRedelivery(boolean preDispatchCheck) throws Exception {
        int brokerPort = port();
        String clientUrl = "tcp://127.0.0.1:" + brokerPort;
        int brokerJmxPort = port();
        AnnotationConfigApplicationContext brokerContext = context("redelivery", brokerPort, brokerJmxPort, false);
        BrokerService broker = brokerContext.getBean(BrokerService.class);
        List<String> poisonCauses = recordPoisonAcknowledgements(broker);
        returnPrefetchedMessageAfterTransportLoss(broker, clientUrl);

        AtomicInteger brokerRedeliveryCount = new AtomicInteger(-1);
        AtomicInteger listenerCalls = new AtomicInteger();
        AtomicReference<Exception> listenerFailure = new AtomicReference<>();
        CountDownLatch dispatched = new CountDownLatch(1);
        ActiveMQConnectionFactory activeMQConnectionFactory = consumerFactory(clientUrl, preDispatchCheck);
        TransportListener dispatchObserver = new DefaultTransportListener() {
            @Override
            public void onCommand(Object command) {
                if (command instanceof MessageDispatch dispatch && dispatch.getMessage() != null) {
                    brokerRedeliveryCount.set(dispatch.getRedeliveryCounter());
                    dispatched.countDown();
                }
            }
        };
        activeMQConnectionFactory.setTransportListener(dispatchObserver);
        try (Connection connection = activeMQConnectionFactory.createConnection();
             Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
             MessageConsumer consumer = createDispatchConsumer(session)) {
            consumer.setMessageListener(message -> {
                listenerCalls.incrementAndGet();
                try {
                    session.commit();
                } catch (JMSException failure) {
                    listenerFailure.set(failure);
                }
            });
            connection.start();
            boolean messageDispatched = dispatched.await(5, TimeUnit.SECONDS);
            assertTrue(messageDispatched);
            assertTrue(brokerRedeliveryCount.get() > 0, "The broker, not a synthetic fixture, must mark the message redelivered");
            assertDispatchAndDeadLetterQueuesEmpty(broker);
            assertNull(listenerFailure.get());
            if (preDispatchCheck) {
                assertEquals(0, listenerCalls.get(), "The baseline loses the message before application processing starts");
                assertEquals(1, poisonCauses.size());
                assertTrue(poisonCauses.get(0).startsWith("listener dispatch[1]"), poisonCauses.toString());
            } else {
                assertEquals(1, listenerCalls.get());
                assertTrue(poisonCauses.isEmpty(), poisonCauses.toString());
            }
            System.out.println("Broker redelivery evidence: preDispatchCheck=" + preDispatchCheck
                    + ", redeliveryCounter=" + brokerRedeliveryCount + ", listenerCalls=" + listenerCalls
                    + ", poisonCauses=" + poisonCauses);
        }
    }

    private void returnPrefetchedMessageAfterTransportLoss(BrokerService broker, String clientUrl) throws Exception {
        ActiveMQConnectionFactory activeMQConnectionFactory = consumerFactory(clientUrl, true);
        CountDownLatch prefetched = new CountDownLatch(1);
        TransportListener prefetchObserver = new DefaultTransportListener() {
            @Override
            public void onCommand(Object command) {
                if (command instanceof MessageDispatch dispatch && dispatch.getMessage() != null) {
                    prefetched.countDown();
                }
            }
        };
        activeMQConnectionFactory.setTransportListener(prefetchObserver);
        sendPersistentMessage(activeMQConnectionFactory);
        try (ActiveMQConnection connection = (ActiveMQConnection) activeMQConnectionFactory.createConnection();
             Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
             MessageConsumer ignored = createDispatchConsumer(session)) {
            connection.start();
            boolean messagePrefetched = prefetched.await(5, TimeUnit.SECONDS);
            assertTrue(messagePrefetched);
            // No receive/listener/rollback occurred. A broken TCP transport leaves delivery status unknown to the broker.
            connection.getTransport().stop();
            ActiveMQQueue dispatchDestination = new ActiveMQQueue("domibus.internal.dispatch.queue");
            org.apache.activemq.broker.region.Destination dispatchQueue = broker.getDestination(dispatchDestination);
            awaitCondition(() -> dispatchQueue.getConsumers().isEmpty()
                    && dispatchQueue.getDestinationStatistics().getInflight().getCount() == 0,
                    "The broker must reclaim the prefetched message from the disconnected consumer");
            assertEquals(1, dispatchQueue.getDestinationStatistics().getMessages().getCount());
        }
    }

    private ActiveMQConnectionFactory consumerFactory(String clientUrl, boolean preDispatchCheck) {
        ActiveMQConnectionFactory activeMQConnectionFactory;
        if (preDispatchCheck) {
            activeMQConnectionFactory = new ActiveMQConnectionFactory("domibus", "test-password", clientUrl);
            activeMQConnectionFactory.getRedeliveryPolicy().setMaximumRedeliveries(0);
            assertTrue(activeMQConnectionFactory.getRedeliveryPolicy().isPreDispatchCheck());
        } else {
            activeMQConnectionFactory = configuredConsumerFactory(clientUrl);
        }
        activeMQConnectionFactory.getPrefetchPolicy().setQueuePrefetch(1);
        activeMQConnectionFactory.setCloseTimeout(1000);
        return activeMQConnectionFactory;
    }

    private ActiveMQConnectionFactory configuredConsumerFactory(String clientUrl) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        contexts.add(context);
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "false")
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, clientUrl)
                .withProperty(ACTIVE_MQ_USERNAME, "domibus")
                .withProperty(ACTIVE_MQ_PASSWORD, "test-password");
        context.setEnvironment(environment);
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        when(domibusPropertyProvider.getProperty(anyString())).thenAnswer(call -> environment.getProperty(call.getArgument(0)));
        when(domibusPropertyProvider.getIntegerProperty(ACTIVE_MQ_CONNECTION_CLOSE_TIMEOUT)).thenReturn(1000);
        when(domibusPropertyProvider.getIntegerProperty(ACTIVE_MQ_CONNECTION_CONNECT_RESPONSE_TIMEOUT)).thenReturn(0);
        context.registerBean(DomibusPropertyProvider.class, () -> domibusPropertyProvider);
        context.register(DomibusActiveMQConfiguration.class, DomibusJMSActiveMQQueueConfiguration.class);
        context.refresh();
        ActiveMQConnectionFactory activeMQConnectionFactory = context.getBean(ActiveMQConnectionFactory.class);
        ActiveMQQueue sendMessageQueue = context.getBean(SEND_MESSAGE_QUEUE, ActiveMQQueue.class);
        RedeliveryPolicy sendRedeliveryPolicy = activeMQConnectionFactory.getRedeliveryPolicyMap().getEntryFor(sendMessageQueue);
        assertFalse(sendRedeliveryPolicy.isPreDispatchCheck());
        assertEquals(0, sendRedeliveryPolicy.getMaximumRedeliveries());
        ActiveMQQueue archiveQueue = new ActiveMQQueue("domibus.internal.earchive.queue");
        RedeliveryPolicy archiveRedeliveryPolicy = activeMQConnectionFactory.getRedeliveryPolicyMap().getEntryFor(archiveQueue);
        assertTrue(archiveRedeliveryPolicy.isPreDispatchCheck());
        assertTrue(activeMQConnectionFactory.getRedeliveryPolicyMap().getDefaultEntry().isPreDispatchCheck());
        assertEquals(0, activeMQConnectionFactory.getRedeliveryPolicyMap().getDefaultEntry().getMaximumRedeliveries());
        return activeMQConnectionFactory;
    }

    private static MessageProducer createDispatchProducer(Session session) throws JMSException {
        Queue queue = session.createQueue("domibus.internal.dispatch.queue");
        return session.createProducer(queue);
    }

    private static MessageConsumer createDispatchConsumer(Session session) throws JMSException {
        Queue queue = session.createQueue("domibus.internal.dispatch.queue");
        return session.createConsumer(queue);
    }

    private static void sendPersistentMessage(ActiveMQConnectionFactory activeMQConnectionFactory) throws JMSException {
        try (Connection connection = activeMQConnectionFactory.createConnection();
             Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
             MessageProducer producer = createDispatchProducer(session)) {
            producer.setDeliveryMode(DeliveryMode.PERSISTENT);
            TextMessage message = session.createTextMessage("persistent message awaiting business processing");
            producer.send(message);
            session.commit();
        }
    }

    private static List<String> recordPoisonAcknowledgements(BrokerService broker) throws Exception {
        List<String> poisonCauses = new CopyOnWriteArrayList<>();
        MutableBrokerFilter brokerFilter = (MutableBrokerFilter) broker.getBroker().getAdaptor(MutableBrokerFilter.class);
        // Observe actual wire acknowledgements without changing the shipped redelivery/discarding plugin chain.
        BrokerFilter acknowledgementObserver = new BrokerFilter(brokerFilter.getNext()) {
            @Override
            public void acknowledge(ConsumerBrokerExchange consumerBrokerExchange, MessageAck acknowledgement) throws Exception {
                if (acknowledgement.isPoisonAck()) {
                    poisonCauses.add(acknowledgement.getPoisonCause().getMessage());
                }
                super.acknowledge(consumerBrokerExchange, acknowledgement);
            }
        };
        brokerFilter.setNext(acknowledgementObserver);
        return poisonCauses;
    }

    private static void assertDispatchAndDeadLetterQueuesEmpty(BrokerService broker) throws Exception {
        ActiveMQQueue dispatchDestination = new ActiveMQQueue("domibus.internal.dispatch.queue");
        org.apache.activemq.broker.region.Destination dispatchQueue = broker.getDestination(dispatchDestination);
        awaitCondition(() -> dispatchQueue.getDestinationStatistics().getMessages().getCount() == 0
                && dispatchQueue.getDestinationStatistics().getInflight().getCount() == 0,
                "The dispatch message must have been acknowledged or discarded");
        ActiveMQQueue deadLetterDestination = new ActiveMQQueue("domibus.DLQ");
        org.apache.activemq.broker.region.Destination deadLetterQueue = broker.getDestination(deadLetterDestination);
        assertEquals(0, deadLetterQueue.getDestinationStatistics().getMessages().getCount());
    }

    private static void awaitCondition(BooleanSupplier condition, String description) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        boolean conditionSatisfied = condition.getAsBoolean();
        assertTrue(conditionSatisfied, description);
    }

    @Test
    void failedAsyncStartupReleasesSharedStore() throws Exception {
        try (ServerSocket occupied = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            AnnotationConfigApplicationContext failedContext = context("node1", occupied.getLocalPort(), port(), true);
            BrokerService failed = failedContext.getBean(BrokerService.class);
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (!failed.isStopped() && System.nanoTime() < deadline) {
                Thread.sleep(100);
            }
            assertNotNull(failed.getStartException());
            assertTrue(failed.isStopped(), "A failed candidate must release its store lock");
            BrokerService replacement = context("node2", port(), port(), true).getBean(BrokerService.class);
            assertTrue(replacement.waitUntilStarted(15000));
        }
    }

    @Test
    void legacyStandaloneFallbacksStillStartSynchronously() throws Exception {
        AnnotationConfigApplicationContext context = context("legacy", port(), port(), false);
        BrokerService broker = context.getBean(BrokerService.class);
        assertTrue(broker.isStarted());
        assertFalse(broker.isUseShutdownHook(), "Standalone embedded brokers use the same coordinated shutdown ordering");
        assertFalse(broker.isStartAsync());
        assertEquals("localhost", broker.getBrokerName());
        assertEquals(directory.resolve("work/activemq_data").toFile(), broker.getDataDirectoryFile());
        assertEquals(directory.resolve("legacy/temp/activemq").toFile(), broker.getTmpDataDirectory());
        assertEquals(directory.resolve("work/kahadb").toFile(), broker.getPersistenceAdapter().getDirectory());
        assertEquals(directory.resolve("work/activemq_data/localhost/scheduler").toFile(), broker.getSchedulerDirectoryFile());
        assertEquals(1234, broker.getDestination(new ActiveMQQueue("domibus.internal.dispatch.queue")).getMaxBrowsePageSize());
    }

    private AnnotationConfigApplicationContext context(String node, int bindPort, int jmxPort, boolean ha) {
        return context(node, bindPort, jmxPort, ha, Map.of());
    }

    @Test
    void legacyWorkDirectoryAndNonPositiveBrowseLimitRemainCompatible() throws Exception {
        BrokerService broker = context("legacy", port(), port(), false,
                Map.of("domibus.work.location", directory.resolve("legacy-work").toString(), PROP_MAX_BROWSE_SIZE, "0"))
                .getBean(BrokerService.class);
        assertEquals(directory.resolve("legacy-work/work/kahadb").toFile(), broker.getPersistenceAdapter().getDirectory());
        assertEquals(directory.resolve("legacy-work/work/activemq_data").toFile(), broker.getDataDirectoryFile());
        assertEquals(directory.resolve("legacy/temp/activemq").toFile(), broker.getTmpDataDirectory());
        assertEquals(directory.resolve("legacy-work/work/activemq_data/localhost/scheduler").toFile(), broker.getSchedulerDirectoryFile());
        assertEquals(BaseDestination.MAX_BROWSE_PAGE_SIZE,
                broker.getDestination(new ActiveMQQueue("domibus.internal.dispatch.queue")).getMaxBrowsePageSize());
    }

    @Test
    void standaloneExplicitBrokerSettingsAreResolvedInJava() throws Exception {
        String bindUri = "tcp://127.0.0.1:" + port();
        BrokerService broker = context("node1", port(), port(), false,
                Map.of(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, directory.resolve("custom data").toString(),
                        ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, directory.resolve("custom messages").toString(),
                        ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}",
                        ACTIVE_MQ_EMBEDDED_BIND_URI, bindUri,
                        ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://node1:61616,tcp://node2:61616)"))
                .getBean(BrokerService.class);
        assertEquals("domibus-amq-node1", broker.getBrokerName());
        assertEquals(bindUri, broker.getTransportConnectors().get(0).getUri().toString());
        assertEquals(directory.resolve("custom data").toFile(), broker.getDataDirectoryFile());
        assertEquals(directory.resolve("custom messages").toFile(), broker.getPersistenceAdapter().getDirectory());
        assertEquals(directory.resolve("node1/temp/activemq").toFile(), broker.getTmpDataDirectory());
        assertEquals(directory.resolve("custom data/domibus-amq-node1/scheduler").toFile(), broker.getSchedulerDirectoryFile());
    }

    private AnnotationConfigApplicationContext context(String node, int bindPort, int jmxPort, boolean ha, Map<String, Object> overrides) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ACTIVE_MQ_EMBEDDED_ENABLED, "true");
        properties.put("domibus.config.location", directory.toString());
        properties.put("catalina.base", directory.resolve(node).toString());
        properties.put("domibus.node.id", node);
        properties.put(ACTIVE_MQ_BROKER_NAME, ha ? "domibus-amq-node1,domibus-amq-node2" : "localhost");
        properties.put(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "tcp://127.0.0.1:" + bindPort);
        properties.put(ACTIVE_MQ_JMX_ACTIVE, "true");
        properties.put(ACTIVE_MQ_CONNECTOR_PORT, Integer.toString(jmxPort));
        properties.put(ACTIVE_MQ_PERSISTENT, "true");
        properties.put(ACTIVE_MQ_USERNAME, "domibus");
        properties.put(ACTIVE_MQ_PASSWORD, "test-password");
        properties.put(PROP_MAX_BROWSE_SIZE, "1234");
        if (ha) {
            properties.put(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "true");
            properties.put(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}");
            properties.put(ACTIVE_MQ_EMBEDDED_BIND_URI, "tcp://127.0.0.1:" + bindPort);
            properties.put(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, directory.resolve("shared/data").toString());
            properties.put(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, directory.resolve("shared/kahadb").toString());
        }
        properties.putAll(overrides);

        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        contexts.add(context);
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("node-properties", properties));
        DomibusPropertyProvider provider = mock(DomibusPropertyProvider.class);
        when(provider.getProperty(PROP_MAX_BROWSE_SIZE)).thenReturn(properties.get(PROP_MAX_BROWSE_SIZE).toString());
        context.registerBean(DomibusPropertyProvider.class, () -> provider);
        context.register(EmbeddedActiveMQXmlConfiguration.class);
        context.registerBean("brokerFactory", EmbeddedDomibusBrokerFactoryBean.class,
                () -> new EmbeddedDomibusBrokerFactoryBean(new FileSystemResource("src/main/conf/domibus/internal/activemq.xml")));
        assertTimeoutPreemptively(Duration.ofSeconds(10), context::refresh,
                "Spring refresh must not wait for the standby to become master");
        return context;
    }

    private static String text(Message message) throws JMSException {
        assertInstanceOf(TextMessage.class, message);
        return ((TextMessage) message).getText();
    }

    private static int port() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
