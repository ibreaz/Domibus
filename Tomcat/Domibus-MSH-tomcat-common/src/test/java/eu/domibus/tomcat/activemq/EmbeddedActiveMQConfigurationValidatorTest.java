package eu.domibus.tomcat.activemq;

import eu.domibus.api.property.DomibusPropertyException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EmbeddedActiveMQConfigurationValidatorTest {

    private MockEnvironment ha() {
        return haWithoutNodeId().withProperty("domibus.node.id", "node1");
    }

    private MockEnvironment haWithoutNodeId() {
        return new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/config/internal/activemq.xml")
                .withProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "true")
                .withProperty(ACTIVE_MQ_PERSISTENT, "true")
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}")
                .withProperty("catalina.base", "/tomcat/node1")
                .withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI, "tcp://0.0.0.0:61616")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "/shared/data")
                .withProperty(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "/shared/kahadb")
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://node1:61616,tcp://node2:61616)?randomize=false")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "domibus-amq-node1,domibus-amq-node2")
                .withProperty(ACTIVE_MQ_JMXURL, "service:jmx:rmi:///jndi/rmi://node1:1199/jmxrmi,service:jmx:rmi:///jndi/rmi://node2:1199/jmxrmi");
    }

    @Test
    void sharedConfigurationResolvesOneBrokerPerNode() {
        MockEnvironment first = ha();
        MockEnvironment second = ha().withProperty("domibus.node.id", "node2");
        assertDoesNotThrow(() -> new EmbeddedActiveMQConfigurationValidator(first).validate());
        assertDoesNotThrow(() -> new EmbeddedActiveMQConfigurationValidator(second).validate());
        assertEquals("domibus-amq-node1", first.getProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME));
        assertEquals("domibus-amq-node2", second.getProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME));
        assertEquals(first.getProperty(ACTIVE_MQ_BROKER_NAME), second.getProperty(ACTIVE_MQ_BROKER_NAME));
    }

    @Test
    void missingNodeIdProducesActionableConfigurationError() {
        DomibusPropertyException failure = assertThrows(DomibusPropertyException.class,
                () -> new EmbeddedActiveMQConfigurationValidator(haWithoutNodeId()).validate());
        assertEquals("Cannot resolve activeMQ.embedded.brokerName: domibus.node.id is undefined. "
                + "Configure a unique -Ddomibus.node.id value in each Tomcat's local JVM settings.", failure.getMessage());
    }

    @Test
    void explicitBrokerNameDoesNotRequireNodeId() {
        MockEnvironment environment = haWithoutNodeId().withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-node1");
        assertDoesNotThrow(() -> new EmbeddedActiveMQConfigurationValidator(environment).validate());
    }

    @Test
    void otherMissingBrokerNamePlaceholderDoesNotReportMissingNodeId() {
        MockEnvironment environment = ha().withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${broker.node}");
        DomibusPropertyException failure = assertThrows(DomibusPropertyException.class,
                () -> new EmbeddedActiveMQConfigurationValidator(environment).validate());
        assertTrue(failure.getMessage().startsWith("Cannot resolve activeMQ.embedded.brokerName:"));
        assertTrue(failure.getMessage().contains("placeholder 'broker.node' could not be resolved"));
        assertFalse(failure.getMessage().contains("domibus.node.id"));
    }

    @Test
    void circularNodeIdPlaceholderIsNotReportedAsUndefined() {
        MockEnvironment environment = ha().withProperty("domibus.node.id", "${domibus.node.id}");
        DomibusPropertyException failure = assertThrows(DomibusPropertyException.class,
                () -> new EmbeddedActiveMQConfigurationValidator(environment).validate());
        assertTrue(failure.getMessage().contains("placeholder 'domibus.node.id' could not be resolved"));
        assertFalse(failure.getMessage().contains("is undefined"));
    }

    @Test
    void unresolvedUriPlaceholderDoesNotExposeCredentials() {
        MockEnvironment environment = ha().withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI,
                "tcp://user:secret-value@${missing.bind.host}:61616");
        DomibusPropertyException failure = assertThrows(DomibusPropertyException.class,
                () -> new EmbeddedActiveMQConfigurationValidator(environment).validate());
        assertTrue(failure.getMessage().startsWith("Cannot resolve activeMQ.embedded.bind.uri:"));
        assertTrue(failure.getMessage().contains("placeholder 'missing.bind.host' could not be resolved"));
        assertFalse(failure.getMessage().contains("secret-value"));
        assertNull(failure.getCause(), "The Spring cause contains the original URI and must not be logged");
    }

    @Test
    void standaloneRetainsLegacyConfiguration() {
        assertDoesNotThrow(() -> new EmbeddedActiveMQConfigurationValidator(new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/activemq.xml")).validate());
    }

    @Test
    void enablingEmbeddedRequiresAnXmlLocation() {
        assertThrows(DomibusPropertyException.class, () -> new EmbeddedActiveMQConfigurationValidator(new MockEnvironment()).validate());
    }

    @Test
    void rejectsIncompleteAndAmbiguousHaSettings() {
        rejects(ACTIVE_MQ_PERSISTENT, "false");
        rejects(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-node1,domibus-amq-node2");
        rejects(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "unlisted-name");
        rejects(ACTIVE_MQ_EMBEDDED_BIND_URI, "failover:(tcp://node1:61616,tcp://node2:61616)");
        rejects(ACTIVE_MQ_EMBEDDED_BIND_URI, "vm://localhost");
        rejects(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "");
        rejects(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "");
        rejects(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "tcp://node1:61616");
        rejects(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://node1:61616)");
        rejects(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://node1:61616,tcp://node1:61616)");
        rejects(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://0.0.0.0:61616,tcp://node2:61616)");
        rejects(ACTIVE_MQ_JMXURL, "service:jmx:rmi:///jndi/rmi://node1:1199/jmxrmi");
        rejects(ACTIVE_MQ_JMXURL, "service:jmx:rmi:///jndi/rmi://node1:1199/jmxrmi,");
    }

    private void rejects(String property, String value) {
        assertThrows(DomibusPropertyException.class,
                () -> new EmbeddedActiveMQConfigurationValidator(ha().withProperty(property, value)).validate(), property);
    }
}
