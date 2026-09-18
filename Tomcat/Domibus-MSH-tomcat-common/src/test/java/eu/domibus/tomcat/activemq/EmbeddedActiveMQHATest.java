package eu.domibus.tomcat.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.jms.activemq.EmbeddedDomibusBrokerFactoryBean;
import jakarta.jms.*;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.ScheduledMessage;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.BaseDestination;
import org.apache.activemq.broker.jmx.BrokerViewMBean;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.FileSystemResource;

import javax.management.MBeanServerInvocationHandler;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.jms.spi.InternalJMSConstants.PROP_MAX_BROWSE_SIZE;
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

        int standbyJmxPort = port();
        AnnotationConfigApplicationContext second = context("node2", secondPort, standbyJmxPort, true, sharedClientSettings);
        BrokerService standby = second.getBean(BrokerService.class);
        assertFalse(standby.waitUntilStarted(300));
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
