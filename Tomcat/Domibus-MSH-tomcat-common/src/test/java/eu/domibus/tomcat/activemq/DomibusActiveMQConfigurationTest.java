package eu.domibus.tomcat.activemq;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.jms.activemq.DomibusJMSActiveMQQueueConfiguration;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusActiveMQConfigurationTest {

    @Test
    void explicitExternalModeIgnoresEmbeddedXmlAndMasterSlaveSettingsButRetainsClientFailover() {
        String clientUrl = "failover:(tcp://node1:61616,tcp://node2:61616)?randomize=false";
        try (AnnotationConfigApplicationContext context = context(new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "false")
                .withProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "true")
                .withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/not-loaded/activemq.xml")
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, clientUrl))) {
            context.refresh();
            assertEquals(Object.class, context.getBean("brokerFactory").getClass());
            assertTrue(context.getBeansOfType(BrokerService.class).isEmpty());
            assertTrue(context.getBeansOfType(EmbeddedActiveMQXmlConfiguration.class).isEmpty());
            assertFalse(context.containsBean("domibusEmbeddedSchedulerDirectory"));
            assertFalse(context.containsBean("domibusMaxBrowsePageSize"));
            assertEquals(clientUrl, context.getBean(ActiveMQConnectionFactory.class).getBrokerURL());
        }
    }

    @Test
    void legacyExternalModeDoesNotRequireXmlProperty() {
        try (AnnotationConfigApplicationContext context = context(new MockEnvironment()
                .withProperty(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "tcp://external:61616"))) {
            context.refresh();
            assertEquals(Object.class, context.getBean("brokerFactory").getClass());
            assertTrue(context.getBeansOfType(EmbeddedActiveMQXmlConfiguration.class).isEmpty());
            assertFalse(context.containsBean("domibusEmbeddedSchedulerDirectory"));
            assertFalse(context.containsBean("domibusMaxBrowsePageSize"));
        }
    }

    @Test
    void explicitlyEnablingEmbeddedWithoutXmlFailsBeforeStartingBroker() {
        try (AnnotationConfigApplicationContext context = context(new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "true"))) {
            BeanCreationException failure = assertThrows(BeanCreationException.class, context::refresh);
            assertTrue(failure.getMostSpecificCause().getMessage().contains(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE));
        }
    }

    @Test
    void missingNodeIdSurfacesConfigurationErrorBeforeLoadingBrokerXml() {
        try (AnnotationConfigApplicationContext context = context(new MockEnvironment()
                .withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "true")
                .withProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, "true")
                .withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/not-loaded/activemq.xml")
                .withProperty(ACTIVE_MQ_PERSISTENT, "true")
                .withProperty(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "/shared/data")
                .withProperty(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "/shared/kahadb")
                .withProperty("catalina.base", "/tomcat/node1")
                .withProperty(ACTIVE_MQ_EMBEDDED_BROKER_NAME, "domibus-amq-${domibus.node.id}"))) {
            BeanCreationException failure = assertThrows(BeanCreationException.class, context::refresh);
            DomibusPropertyException cause = assertInstanceOf(DomibusPropertyException.class, failure.getMostSpecificCause());
            assertEquals("Cannot resolve activeMQ.embedded.brokerName: domibus.node.id is undefined. "
                    + "Configure a unique -Ddomibus.node.id value in each Tomcat's local JVM settings.", cause.getMessage());
        }
    }

    private AnnotationConfigApplicationContext context(MockEnvironment environment) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        DomibusPropertyProvider properties = mock(DomibusPropertyProvider.class);
        when(properties.getProperty(anyString())).thenAnswer(call -> environment.getProperty(call.getArgument(0)));
        when(properties.getIntegerProperty(ACTIVE_MQ_CONNECTION_CLOSE_TIMEOUT)).thenReturn(15000);
        when(properties.getIntegerProperty(ACTIVE_MQ_CONNECTION_CONNECT_RESPONSE_TIMEOUT)).thenReturn(0);
        context.registerBean(DomibusPropertyProvider.class, () -> properties);
        context.register(DomibusActiveMQConfiguration.class, DomibusJMSActiveMQQueueConfiguration.class);
        return context;
    }
}
