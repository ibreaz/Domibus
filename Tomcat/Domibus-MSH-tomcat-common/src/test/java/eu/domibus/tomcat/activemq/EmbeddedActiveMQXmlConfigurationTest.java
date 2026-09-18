package eu.domibus.tomcat.activemq;

import org.apache.activemq.broker.region.BaseDestination;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.io.File;
import java.nio.file.Path;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EmbeddedActiveMQXmlConfigurationTest {

    @Test
    void legacyBrokerNameAndBindUriAreUsedWhenEmbeddedValuesAreAbsent() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACTIVE_MQ_BROKER_NAME, "localhost")
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "tcp://localhost:61616");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals("localhost", configuration.domibusEmbeddedBrokerName());
        assertEquals("tcp://localhost:61616", configuration.domibusEmbeddedBindUri());
    }

    @Test
    void explicitLocalNameAndBindUriOverrideLegacyClientSettings() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("domibus.node.id", "node1")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "domibus-amq-node1,domibus-amq-node2")
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "failover:(tcp://node1:61616,tcp://node2:61616)")
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}")
                .withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI, "tcp://0.0.0.0:61616");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals("domibus-amq-node1", configuration.domibusEmbeddedBrokerName());
        assertEquals("tcp://0.0.0.0:61616", configuration.domibusEmbeddedBindUri());
    }

    @Test
    void explicitBrokerValuesDoNotRequireLegacyProperties() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "local-broker")
                .withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI, "tcp://localhost:61616")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "shared/data")
                .withProperty(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "shared/messages");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals("local-broker", configuration.domibusEmbeddedBrokerName());
        assertEquals("tcp://localhost:61616", configuration.domibusEmbeddedBindUri());
        assertEquals("shared/data", configuration.domibusEmbeddedDataDirectory());
        assertEquals("shared/messages", configuration.domibusEmbeddedKahadbDirectory());
    }

    @Test
    void directoryDefaultsUseConfigLocation() {
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(
                new MockEnvironment().withProperty(DOMIBUS_CONFIG_LOCATION, "config"));
        assertEquals(Path.of("config/work/activemq_data").toString(), configuration.domibusEmbeddedDataDirectory());
        assertEquals(Path.of("config/work/kahadb").toString(), configuration.domibusEmbeddedKahadbDirectory());
    }

    @Test
    void directoryDefaultsPreferWorkLocation() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DOMIBUS_CONFIG_LOCATION, "config")
                .withProperty("domibus.work.location", "work-location");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals(Path.of("work-location/work/activemq_data").toString(), configuration.domibusEmbeddedDataDirectory());
        assertEquals(Path.of("work-location/work/kahadb").toString(), configuration.domibusEmbeddedKahadbDirectory());
    }

    @Test
    void temporaryDirectoryPrefersTomcatBaseThenWorkThenConfigLocation() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DOMIBUS_CONFIG_LOCATION, "config")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "shared/data");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals(Path.of("config/temp/activemq").toString(), configuration.domibusEmbeddedTmpDataDirectory());
        environment.setProperty("domibus.work.location", "work-location");
        assertEquals(Path.of("work-location/temp/activemq").toString(), configuration.domibusEmbeddedTmpDataDirectory());
        environment.setProperty("catalina.base", "tomcat-node1");
        assertEquals(Path.of("tomcat-node1/temp/activemq").toString(), configuration.domibusEmbeddedTmpDataDirectory());
    }

    @Test
    void temporaryDirectoryHandlesTrailingSeparatorsAtEveryFallbackLevel() {
        Path base = Path.of("tomcat node1").toAbsolutePath();
        for (String property : new String[]{"catalina.base", "domibus.work.location", DOMIBUS_CONFIG_LOCATION}) {
            for (String suffix : new String[]{"", File.separator, File.separator + File.separator}) {
                EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(
                        new MockEnvironment().withProperty(property, base + suffix));
                assertEquals(base.resolve("temp/activemq").toString(), configuration.domibusEmbeddedTmpDataDirectory(),
                        property + "=" + base + suffix);
            }
        }
    }

    @Test
    void defaultStoreDirectoriesHandleTrailingSeparatorsAtEveryFallbackLevel() {
        Path base = Path.of("broker work").toAbsolutePath();
        for (String property : new String[]{"domibus.work.location", DOMIBUS_CONFIG_LOCATION}) {
            for (String suffix : new String[]{"", File.separator, File.separator + File.separator}) {
                EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(
                        new MockEnvironment().withProperty(property, base + suffix));
                assertEquals(base.resolve("work/activemq_data").toString(), configuration.domibusEmbeddedDataDirectory(),
                        property + "=" + base + suffix);
                assertEquals(base.resolve("work/kahadb").toString(), configuration.domibusEmbeddedKahadbDirectory(),
                        property + "=" + base + suffix);
            }
        }
    }

    @Test
    void asynchronousStartupDefaultsToFalseAndFollowsMasterSlaveProperty() {
        MockEnvironment environment = new MockEnvironment();
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertFalse(configuration.domibusEmbeddedStartAsync());
        environment.setProperty("activeMQ.embedded.masterSlave.enabled", "true");
        assertTrue(configuration.domibusEmbeddedStartAsync());
        environment.setProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "false");
        assertFalse(configuration.domibusEmbeddedStartAsync());
    }

    @Test
    void emptyExplicitValuesDoNotActivateAbsentPropertyFallbacks() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "")
                .withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI, "")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "")
                .withProperty(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "")
                .withProperty("catalina.base", "");
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals("", configuration.domibusEmbeddedBrokerName());
        assertEquals("", configuration.domibusEmbeddedBindUri());
        assertEquals("", configuration.domibusEmbeddedDataDirectory());
        assertEquals("", configuration.domibusEmbeddedKahadbDirectory());
        assertEquals(Path.of("/temp/activemq").toString(), configuration.domibusEmbeddedTmpDataDirectory());
    }

    @Test
    void blankBrokerNameAndBindUriDoNotUseConfiguredLegacyFallbacks() {
        for (String value : new String[]{"", " \t "}) {
            MockEnvironment environment = new MockEnvironment()
                    .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, value)
                    .withProperty(ACTIVE_MQ_EMBEDDED_BIND_URI, value)
                    .withProperty(ACTIVE_MQ_BROKER_NAME, "legacy-broker")
                    .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "tcp://localhost:61616");
            EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
            assertEquals(value, configuration.domibusEmbeddedBrokerName());
            assertEquals(value, configuration.domibusEmbeddedBindUri());
        }
    }

    @Test
    void browseSizeUsesConfiguredPositiveValueOrPackagedDefault() {
        MockEnvironment environment = new MockEnvironment();
        EmbeddedActiveMQXmlConfiguration configuration = new EmbeddedActiveMQXmlConfiguration(environment);
        assertEquals(10000, configuration.domibusMaxBrowsePageSize());

        environment.setProperty(DOMIBUS_JMS_QUEUE_MAX_BROWSE_SIZE, "1234");
        assertEquals(1234, configuration.domibusMaxBrowsePageSize());
    }

    @Test
    void nonPositiveBrowseSizesUseActiveMQDefault() {
        for (String value : new String[]{"0", "-1"}) {
            MockEnvironment environment = new MockEnvironment().withProperty(DOMIBUS_JMS_QUEUE_MAX_BROWSE_SIZE, value);
            assertEquals(BaseDestination.MAX_BROWSE_PAGE_SIZE,
                    new EmbeddedActiveMQXmlConfiguration(environment).domibusMaxBrowsePageSize());
        }
    }

    @Test
    void standalonePreservesConfigLocationAndLegacyBrokerName() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DOMIBUS_CONFIG_LOCATION, "config")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "localhost");
        assertEquals(Path.of("config/work/activemq_data/localhost/scheduler").toString(),
                new EmbeddedActiveMQXmlConfiguration(environment).domibusEmbeddedSchedulerDirectory());
    }

    @Test
    void workLocationTakesPrecedenceOverConfigLocation() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DOMIBUS_CONFIG_LOCATION, "config")
                .withProperty("domibus.work.location", "work-location")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "localhost");
        assertEquals(Path.of("work-location/work/activemq_data/localhost/scheduler").toString(),
                new EmbeddedActiveMQXmlConfiguration(environment).domibusEmbeddedSchedulerDirectory());
    }

    @Test
    void standaloneExplicitDirectoryAndResolvedLocalNameTakePrecedence() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(DOMIBUS_CONFIG_LOCATION, "config")
                .withProperty("domibus.work.location", "work-location")
                .withProperty("domibus.node.id", "node1")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "custom data")
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "legacy-name");
        assertEquals(Path.of("custom data/domibus-amq-node1/scheduler").toString(),
                new EmbeddedActiveMQXmlConfiguration(environment).domibusEmbeddedSchedulerDirectory());
    }

    @Test
    void haCandidatesWithDifferentNamesResolveTheSameSharedSchedulerDirectory() {
        for (String node : new String[]{"node1", "node2"}) {
            MockEnvironment environment = new MockEnvironment()
                    .withProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "true")
                    .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "shared/data")
                    .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-" + node);
            assertEquals(Path.of("shared/data/scheduler").toString(),
                    new EmbeddedActiveMQXmlConfiguration(environment).domibusEmbeddedSchedulerDirectory());
        }
    }

    @Test
    void emptyEmbeddedNameRetainsLegacySchedulerFallback() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "data")
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "")
                .withProperty(ACTIVE_MQ_BROKER_NAME, "localhost");
        assertEquals(Path.of("data/localhost/scheduler").toString(),
                new EmbeddedActiveMQXmlConfiguration(environment).domibusEmbeddedSchedulerDirectory());
    }

    @Test
    void unusedComputedBeansDoNotRequireSettingsFromCustomXml() {
        // A custom XML can define its own paths and browse policies without referencing these beans.
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "true"));
            context.register(EmbeddedActiveMQXmlConfiguration.class);
            assertDoesNotThrow(context::refresh);
            for (String bean : new String[]{"domibusEmbeddedBrokerName", "domibusEmbeddedBindUri",
                    "domibusEmbeddedDataDirectory", "domibusEmbeddedKahadbDirectory", "domibusEmbeddedTmpDataDirectory",
                    "domibusEmbeddedStartAsync", "domibusEmbeddedSchedulerDirectory", "domibusMaxBrowsePageSize"}) {
                assertTrue(context.containsBean(bean), bean);
                assertFalse(context.getBeanFactory().containsSingleton(bean), bean);
            }
        }
    }
}
