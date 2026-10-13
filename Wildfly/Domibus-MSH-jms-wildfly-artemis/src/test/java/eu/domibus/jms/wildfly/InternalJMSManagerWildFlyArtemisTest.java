package eu.domibus.jms.wildfly;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.jms.JMSDestinationHelper;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.jms.spi.helper.JMSSelectorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.activemq.artemis.api.core.RoutingType;
import org.apache.activemq.artemis.api.core.management.ActiveMQServerControl;
import org.apache.activemq.artemis.api.core.management.AddressControl;
import org.apache.activemq.artemis.api.core.management.ObjectNameBuilder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.core.MessageCreator;

import jakarta.jms.MapMessage;
import javax.management.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.ACTIVE_MQ_ARTEMIS_BROKER;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_INTERNAL_ADDRESS_EXPRESSION;
import static eu.domibus.jms.wildfly.InternalJMSManagerWildFlyArtemis.JMS_CORRELATION_ID;
import static org.apache.activemq.artemis.api.core.SimpleString.toSimpleString;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Ion Perpegel
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
public class InternalJMSManagerWildFlyArtemisTest {

    @InjectMocks
    InternalJMSManagerWildFlyArtemis jmsManager;

    @Mock
    MBeanServer mBeanServer;

    @Mock
    ActiveMQServerControl activeMQServerControl;

    @Mock
    private JmsOperations jmsOperations;

    @Mock
    JMSDestinationHelper jmsDestinationHelper;

    @Mock
    JMSSelectorUtil jmsSelectorUtil;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private ServerInfoService serverInfoService;

    @Test
    public void sendsToConfiguredDestinationWithoutManagementLookup() {
        jakarta.jms.Queue queue = Mockito.mock(jakarta.jms.Queue.class);
        InternalJmsMessage message = new InternalJmsMessage();
        message.setContent("success notification");

        jmsManager.sendMessage(message, queue, jmsOperations);

        Mockito.verify(jmsOperations).send(Mockito.eq(queue), Mockito.any(MessageCreator.class));
        Mockito.verifyNoInteractions(mBeanServer, activeMQServerControl, jmsDestinationHelper);
    }

    @Test
    public void createFilterFromJMSSelector_null() {
        assertNull(jmsManager.createFilterFromJMSSelector(null));
    }

    @Test
    public void createFilterFromJMSSelector_empty() {
        assertNull(jmsManager.createFilterFromJMSSelector(""));
    }

    @Test
    public void createFilterFromJMSSelector_OK() {
        assertEquals("AMQUserID",jmsManager.createFilterFromJMSSelector("JMSMessageID"));
    }

    @Test
    public void testConvertMapMessage() throws Exception {
        MapMessage mapMessage = Mockito.mock(MapMessage.class);
        final String jmsType = "mytype";
        final Date jmsTimestamp = new Date();
        final String jmsId1 = "jmsId1";
        final List<String> allPropertyNames = Arrays.asList("JMSProp1", "totalNumberOfPayloads");
        String theCorrelationId = "theCorrelationId";

        Mockito.when(mapMessage.getJMSType()).thenReturn(jmsType);
        Mockito.when(mapMessage.getJMSTimestamp()).thenReturn(jmsTimestamp.getTime());
        Mockito.when(mapMessage.getJMSMessageID()).thenReturn(jmsId1);
        Mockito.when(mapMessage.getPropertyNames()).thenReturn(new Vector(allPropertyNames).elements());
        Mockito.when(mapMessage.getStringProperty("JMSProp1")).thenReturn("JMSValue1");
        Mockito.when(mapMessage.getJMSCorrelationID()).thenReturn(theCorrelationId);
        Mockito.when(mapMessage.getStringProperty("totalNumberOfPayloads")).thenReturn("5");

        InternalJmsMessage internalJmsMessage = jmsManager.convert(mapMessage);

        assertEquals(jmsType, internalJmsMessage.getType());
        assertEquals(internalJmsMessage.getTimestamp(), jmsTimestamp);
        assertEquals(jmsId1, internalJmsMessage.getId());
        assertEquals(theCorrelationId, internalJmsMessage.getJmsCorrelationId());

        Map<String, String> properties = internalJmsMessage.getProperties();
        assertEquals(3, properties.size());
        assertEquals("JMSValue1", properties.get("JMSProp1"));
        assertEquals("5", properties.get("totalNumberOfPayloads"));
        assertEquals(theCorrelationId, properties.get(JMS_CORRELATION_ID));
        assertNull(properties.get("payload_1"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap() throws Exception {
        AddressControl sendAddressControl = Mockito.mock(AddressControl.class);
        AddressControl splitAndJoinAddressControl = Mockito.mock(AddressControl.class);
        final String[] addressNames = {"jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSplitAndJoinQueue"};
        final String[] sendQueueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        final String[] splitAndJoinQueueNames = {"jms.queue.DomibusSplitAndJoinQueue1"};

        Mockito.when(domibusPropertyProvider.getProperty(ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn("localhost");
        Mockito.when(activeMQServerControl.getAddressNames()).thenReturn(addressNames);
        Mockito.when(sendAddressControl.getQueueNames()).thenReturn(sendQueueNames);
        Mockito.when(splitAndJoinAddressControl.getQueueNames()).thenReturn(splitAndJoinQueueNames);

        Map<String, ObjectName> sendQueueMap = Arrays.stream(sendQueueNames)
                .collect(Collectors.toMap(Function.identity(),
                        queueName -> getQueueObjectName("jms.queue.DomibusSendMessageQueue", queueName)));
        Map<String, ObjectName> splitAndJoinQueueMap = Arrays.stream(splitAndJoinQueueNames)
                .collect(Collectors.toMap(Function.identity(),
                        queueName -> getQueueObjectName("jms.queue.DomibusSplitAndJoinQueue", queueName)));

        Mockito.doReturn(sendQueueMap)
                .when(jmsManager).getAddressQueueMap(Mockito.eq("jms.queue.DomibusSendMessageQueue"), Mockito.eq(sendQueueNames), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any());
        Mockito.doReturn(splitAndJoinQueueMap)
                .when(jmsManager).getAddressQueueMap(Mockito.eq("jms.queue.DomibusSplitAndJoinQueue"), Mockito.eq(splitAndJoinQueueNames), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any());

        Map<String, ObjectName> queues = jmsManager.getQueueMap(RoutingType.ANYCAST);

        Set<String> expected = new HashSet<>(Arrays.asList(
                "jms.queue.DomibusSendMessageQueue1->" + getQueueObjectName("jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSendMessageQueue1"),
                "jms.queue.DomibusSplitAndJoinQueue1->" + getQueueObjectName("jms.queue.DomibusSplitAndJoinQueue", "jms.queue.DomibusSplitAndJoinQueue1"),
                "jms.queue.DomibusSendMessageQueue2->" + getQueueObjectName("jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSendMessageQueue2")));
        Set<String> actual = queues.entrySet().stream()
                .map(entry -> entry.getKey() + "->" + entry.getValue().toString())
                .collect(Collectors.toSet());
        Assertions.assertEquals(expected, actual, "Should have built the map of queue object names from the provided addresses");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_IgnoresInternalAddresses() throws Exception {
        AddressControl internalAddressControl = Mockito.mock(AddressControl.class);
        final String[] addressNames = {"$.artemis.internal.my-cluster"};
        Mockito.when(domibusPropertyProvider.getProperty(ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn("localhost");
        Mockito.when(domibusPropertyProvider.getProperty(DOMIBUS_JMS_INTERNAL_ADDRESS_EXPRESSION)).thenReturn("\\$\\.artemis\\.internal\\..*");
        Mockito.when(activeMQServerControl.getAddressNames()).thenReturn(addressNames);
        jmsManager.getQueueMap(RoutingType.ANYCAST);
        Mockito.verify(internalAddressControl, Mockito.never()).getQueueNames();
        Mockito.verify(jmsManager, Mockito.never()).getAddressQueueMap(Mockito.eq("$.artemis.internal.my-cluster"), Mockito.any(), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_NetworkTopology() throws Exception {
        AddressControl sendAddressControl = Mockito.mock(AddressControl.class);
        final String[] addressNames = {"jms.queue.DomibusSendMessageQueue"};
        final String[] sendQueueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        final String[] nodeIds = {"03d9638d-358a-11ec-8f90-0242ac140003", "e88c4097-3589-11ec-8c9e-0242ac140004"};
        Mockito.when(domibusPropertyProvider.getProperty(ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn("localhost");
        Mockito.when(activeMQServerControl.getAddressNames()).thenReturn(addressNames);
        Mockito.when(activeMQServerControl.listNetworkTopology()).thenReturn("[{\"nodeID\": \"03d9638d-358a-11ec-8f90-0242ac140003\"}, {\"nodeID\": \"e88c4097-3589-11ec-8c9e-0242ac140004\"}]");
        Mockito.when(sendAddressControl.getQueueNames()).thenReturn(sendQueueNames);
        jmsManager.getQueueMap(RoutingType.ANYCAST);
        Mockito.verify(jmsManager).getAddressQueueMap(Mockito.eq("jms.queue.DomibusSendMessageQueue"), Mockito.eq(sendQueueNames), Mockito.eq(nodeIds), Mockito.eq(RoutingType.ANYCAST), Mockito.any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_IgnoresAddressesThrowingExceptions_getQueueNames() throws Exception {
        AddressControl sendAddressControl = Mockito.mock(AddressControl.class);
        AddressControl splitAndJoinAddressControl = Mockito.mock(AddressControl.class);
        final String[] addressNames = {"jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSplitAndJoinQueue"};
        final String[] sendQueueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        Mockito.when(domibusPropertyProvider.getProperty(ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn("localhost");
        Mockito.when(activeMQServerControl.getAddressNames()).thenReturn(addressNames);
        Mockito.when(sendAddressControl.getQueueNames()).thenReturn(sendQueueNames);
        Mockito.when(splitAndJoinAddressControl.getQueueNames()).thenThrow(new Exception());
        Map<String, ObjectName> sendQueueMap = Arrays.stream(sendQueueNames)
                .collect(Collectors.toMap(Function.identity(),
                        queueName -> getQueueObjectName("jms.queue.DomibusSendMessageQueue", queueName)));
        Mockito.doReturn(sendQueueMap)
                .when(jmsManager).getAddressQueueMap(Mockito.eq("jms.queue.DomibusSendMessageQueue"), Mockito.eq(sendQueueNames), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any());
        Map<String, ObjectName> queues = jmsManager.getQueueMap(RoutingType.ANYCAST);
        Set<String> expected = new HashSet<>(Arrays.asList(
                "jms.queue.DomibusSendMessageQueue1->" + getQueueObjectName("jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSendMessageQueue1"),
                "jms.queue.DomibusSendMessageQueue2->" + getQueueObjectName("jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSendMessageQueue2")));
        Set<String> actual = queues.entrySet().stream()
                .map(entry -> entry.getKey() + "->" + entry.getValue().toString())
                .collect(Collectors.toSet());
        Assertions.assertEquals(expected, actual, "Should have built the map of queue object names from the provided addresses");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_IgnoresAddressesThrowingExceptions_getAddressQueueNames() throws Exception {
        AddressControl sendAddressControl = Mockito.mock(AddressControl.class);
        AddressControl splitAndJoinAddressControl = Mockito.mock(AddressControl.class);
        final String[] addressNames = {"jms.queue.DomibusSendMessageQueue", "jms.queue.DomibusSplitAndJoinQueue"};
        final String[] sendQueueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        final String[] splitAndJoinQueueNames = {"jms.queue.DomibusSplitAndJoinQueue1"};
        Mockito.when(domibusPropertyProvider.getProperty(ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn("localhost");
        Mockito.when(activeMQServerControl.getAddressNames()).thenReturn(addressNames);
        Mockito.when(sendAddressControl.getQueueNames()).thenReturn(sendQueueNames);
        Mockito.when(jmsManager.getAddressQueueMap(Mockito.eq("jms.queue.DomibusSendMessageQueue"), Mockito.eq(sendQueueNames), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any())).thenThrow(new DomibusJMXException("Error creating object name for address [jms.queue.DomibusSendMessageQueue]", new Exception()));
        Mockito.when(splitAndJoinAddressControl.getQueueNames()).thenReturn(splitAndJoinQueueNames);
        Map<String, ObjectName> splitAndJoinQueueMap = Arrays.stream(splitAndJoinQueueNames)
                .collect(Collectors.toMap(Function.identity(),
                        queueName -> getQueueObjectName("jms.queue.DomibusSplitAndJoinQueue", queueName)));
        Mockito.doReturn(splitAndJoinQueueMap)
                .when(jmsManager).getAddressQueueMap(Mockito.eq("jms.queue.DomibusSplitAndJoinQueue"), Mockito.eq(splitAndJoinQueueNames), Mockito.isNull(), Mockito.eq(RoutingType.ANYCAST), Mockito.any());
        Map<String, ObjectName> queues = jmsManager.getQueueMap(RoutingType.ANYCAST);
        Set<String> expected = new HashSet<>(Arrays.asList(
                "jms.queue.DomibusSplitAndJoinQueue1->" + getQueueObjectName("jms.queue.DomibusSplitAndJoinQueue", "jms.queue.DomibusSplitAndJoinQueue1")));
        Set<String> actual = queues.entrySet().stream()
                .map(entry -> entry.getKey() + "->" + entry.getValue().toString())
                .collect(Collectors.toSet());
        Assertions.assertEquals(expected, actual, "Should have built the map of queue object names from the provided addresses");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_Queues() throws Exception {
        final Map<String, ObjectName> queueObjectNames = new HashMap<>();
        queueObjectNames.put("queue", ObjectName.getInstance("domain:address=queue"));
        Mockito.when(jmsManager.getQueueMap(RoutingType.ANYCAST)).thenReturn(queueObjectNames);
        Map<String, ObjectName> queues = jmsManager.getQueueMap();
        Assertions.assertEquals(queueObjectNames, queues, "Should have returned the correct queue object names");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetQueueMap_Topics() throws Exception {
        final Map<String, ObjectName> topicObjectNames = new HashMap<>();
        topicObjectNames.put("topic", ObjectName.getInstance("domain:address=topic"));
        Mockito.when(jmsManager.getQueueMap(RoutingType.MULTICAST)).thenReturn(topicObjectNames);
        Map<String, ObjectName> topics = jmsManager.getTopicMap();
        Assertions.assertEquals(topicObjectNames, topics, "Should have returned the correct topic object names");
    }

    @Test
    public void testGetAddressQueueMap() throws Exception {
        ObjectNameBuilder objectNameBuilder = Mockito.mock(ObjectNameBuilder.class);
        final String addressName = "jms.queue.DomibusSendMessageQueue";
        final String[] queueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        Mockito.when(objectNameBuilder.getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueue1"), RoutingType.ANYCAST))
                .thenReturn(getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue1"));
        Mockito.when(objectNameBuilder.getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueue2"), RoutingType.ANYCAST))
                .thenReturn(getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue2"));
        Map<String, ObjectName> queues = jmsManager.getAddressQueueMap(addressName, queueNames, null, RoutingType.ANYCAST, objectNameBuilder);
        Set<String> expected = new HashSet<>(Arrays.asList(
                "jms.queue.DomibusSendMessageQueue1->" + getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue1"),
                "DomibusSendMessageQueue1->" + getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue1"),
                "jms.queue.DomibusSendMessageQueue2->" + getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue2"),
                "DomibusSendMessageQueue2->" + getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue2")));
        Set<String> actual = queues.entrySet().stream()
                .map(entry -> entry.getKey() + "->" + entry.getValue().toString())
                .collect(Collectors.toSet());
        Assertions.assertEquals(expected, actual, "Should have built the map of queue object names for the provided address");
        Assertions.assertSame(queues.get("jms.queue.DomibusSendMessageQueue1"), queues.get("DomibusSendMessageQueue1"), "Should have created entries for both the fully qualified and the non qualified queue names (first queue)");
        Assertions.assertSame(queues.get("jms.queue.DomibusSendMessageQueue2"), queues.get("DomibusSendMessageQueue2"), "Should have created entries for both the fully qualified and the non qualified queue names (first queue)");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetAddressQueueMap_IgnoresClusterQueueNames() throws Exception {
        ObjectNameBuilder objectNameBuilder = Mockito.mock(ObjectNameBuilder.class);
        final String addressName = "jms.queue.DomibusSendMessageQueue";
        final String[] queueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueuee88c4097-3589-11ec-8c9e-0242ac140004"};
        final String[] nodeIds = {"03d9638d-358a-11ec-8f90-0242ac140003", "e88c4097-3589-11ec-8c9e-0242ac140004"};
        Mockito.when(objectNameBuilder.getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueue1"), RoutingType.ANYCAST))
                .thenReturn(getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue1"));
        jmsManager.getAddressQueueMap(addressName, queueNames, nodeIds, RoutingType.ANYCAST, objectNameBuilder);
        Mockito.verify(objectNameBuilder, Mockito.never()).getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueuee88c4097-3589-11ec-8c9e-0242ac140004"), RoutingType.ANYCAST);
    }

    @Test
    public void testGetAddressQueueMap_throwsException() throws Exception {
        ObjectNameBuilder objectNameBuilder = Mockito.mock(ObjectNameBuilder.class);
        final String addressName = "jms.queue.DomibusSendMessageQueue";
        final String[] queueNames = {"jms.queue.DomibusSendMessageQueue1", "jms.queue.DomibusSendMessageQueue2"};
        Mockito.when(objectNameBuilder.getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueue1"), RoutingType.ANYCAST))
                .thenReturn(getQueueObjectName(addressName, "jms.queue.DomibusSendMessageQueue1"));
        Mockito.when(objectNameBuilder.getQueueObjectName(toSimpleString(addressName), toSimpleString("jms.queue.DomibusSendMessageQueue2"), RoutingType.ANYCAST))
                .thenThrow(new Exception());
        Assertions.assertThrows(DomibusJMXException.class, () -> jmsManager.getAddressQueueMap(addressName, queueNames, null, RoutingType.ANYCAST, objectNameBuilder));

    }

    private ObjectName getQueueObjectName(String addressName, String queueName) throws RuntimeException {
        try {
            return ObjectName.getInstance("org.apache.activemq.artemis:broker=\"localhost\",component=addresses,address=\""
                    + addressName + "\",subcomponent=queues,routing-type=\"anycast\",queue=\"" + queueName + "\"");
        } catch (MalformedObjectNameException e) {
            throw new RuntimeException(e);
        }
    }
}
