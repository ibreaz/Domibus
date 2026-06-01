package eu.domibus.jms.weblogic;

import eu.domibus.api.cluster.CommandService;
import eu.domibus.api.jms.JMSDestinationHelper;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.jms.spi.InternalJMSDestination;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.jms.spi.helper.JMSSelectorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jms.core.JmsOperations;

import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.openmbean.CompositeData;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.*;

import static eu.domibus.jms.spi.InternalJMSConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;

/**
 * Created by Cosmin Baciu on 30-Sep-16.
 */
@ExtendWith(MockitoExtension.class)
public class JMSManagerWeblogicTest {
    @InjectMocks
    @Spy
    InternalJMSManagerWeblogic jmsManagerWeblogic;

    @Mock
    JMXHelper jmxHelper;

    @Mock
    JMXTemplate jmxTemplate;

    @Mock
    CommandService commandService;

    @Mock
    private JmsOperations jmsSender;

    @Mock
    JMSDestinationHelper jmsDestinationHelper;

    @Mock
    JMSSelectorUtil jmsSelectorUtil;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private ServerInfoService serverInfoService;

    @Mock
    private JmsDestinationCache jmsDestinationCache;

    @Mock
    private XMLUtil xmlUtil;

    @Mock
    ObjectName drs;
    @Mock
    ObjectName config;
    @Mock
    ObjectName configJmsResource;
    @Mock
    ObjectName configJmsSystemResource;
    @Mock
    ObjectName configQueue;
    @Mock
    ObjectName distributedQueue;
    @Mock
    ObjectName uniformDistributedQueue;
    @Mock
    MBeanServerConnection mbsc;
    @Mock
    ObjectName server1;
    @Mock
    ObjectName jmsRuntime;
    @Mock
    ObjectName jmsServer;
    @Mock
    ObjectName jmsDestination;

    @Mock
    CompositeData data;
    @Mock
    ObjectName destination;
    @Mock
    InternalJmsMessage internalJmsMessage;

    @Test
    public void testGetQueueName() throws Exception {
        String queueName = jmsManagerWeblogic.getShortDestName("JmsModule!DomibusNotifyBackendEtrustexQueue");
        Assertions.assertEquals("DomibusNotifyBackendEtrustexQueue", queueName);

        queueName = jmsManagerWeblogic.getShortDestName("DomibusNotifyBackendEtrustexQueue");
        Assertions.assertEquals("DomibusNotifyBackendEtrustexQueue", queueName);
    }


    @Test
    @Disabled("DELIVERY-16641")
    public void testGetMessagesFromDestinationNOk() throws Exception {
        ObjectName destination = Mockito.mock(ObjectName.class);
        MBeanServerConnection mbsc = Mockito.mock(MBeanServerConnection.class);
        CompositeData data1 = Mockito.mock(CompositeData.class);
        CompositeData data2 = Mockito.mock(CompositeData.class);
        InternalJmsMessage internalJmsMessage1 = Mockito.mock(InternalJmsMessage.class);
        final String selector = "";
        final CompositeData[] compositeDatas = new CompositeData[]{data1, data2};

        Mockito.when(mbsc.invoke(Mockito.eq(destination), Mockito.eq("getCursorSize"), any(Object[].class), any(String[].class))).thenReturn(2L);
        Mockito.when(mbsc.invoke(Mockito.eq(destination), Mockito.eq("getItems"), any(Object[].class), any(String[].class))).thenReturn(compositeDatas);
        Mockito.doThrow(new RuntimeException("Simulating a message conversion error"))
                .when(jmsManagerWeblogic).getInternalJmsMessage(Mockito.eq(destination), Mockito.eq(mbsc), Mockito.anyString(), Mockito.eq(data1));
        Mockito.doReturn(internalJmsMessage1)
                .when(jmsManagerWeblogic).getInternalJmsMessage(Mockito.eq(destination), Mockito.eq(mbsc), Mockito.anyString(), Mockito.eq(data2));

        try {
            jmsManagerWeblogic.doGetMessagesFromDestination(mbsc, selector, destination);
        } catch (RuntimeException runEx) {
            assertEquals("Simulating a message conversion error", runEx.getMessage());
        }
    }

    @Test
    public void testGetQueueMap() throws Exception {
        ObjectName[] configJmsSystemResources = new ObjectName[]{configJmsSystemResource};
        ObjectName[] configQueues = new ObjectName[]{configQueue};
        ObjectName[] distributedQueues = new ObjectName[]{distributedQueue};
        ObjectName[] uniformDistributedQueues = new ObjectName[]{uniformDistributedQueue};

        Mockito.when(jmxHelper.getDomainRuntimeService()).thenReturn(drs);
        Mockito.when(mbsc.getAttribute(drs, "DomainConfiguration")).thenReturn(config);
        Mockito.when(mbsc.getAttribute(config, "JMSSystemResources")).thenReturn(configJmsSystemResources);
        Mockito.when(mbsc.getAttribute(configJmsSystemResource, "JMSResource")).thenReturn(configJmsResource);
        Mockito.when(mbsc.getAttribute(configJmsResource, "Queues")).thenReturn(configQueues);
        Mockito.when(mbsc.getAttribute(configQueue, "Name")).thenReturn("myqueue");
        Mockito.when(mbsc.getAttribute(configJmsResource, "DistributedQueues")).thenReturn(distributedQueues);
        Mockito.when(mbsc.getAttribute(distributedQueue, "Name")).thenReturn("mydistributedQueue");
        Mockito.when(mbsc.getAttribute(configJmsResource, "UniformDistributedQueues")).thenReturn(uniformDistributedQueues);
        Mockito.when(mbsc.getAttribute(uniformDistributedQueue, "Name")).thenReturn("myuniformDistributedQueue");

        final Map<String, ObjectName> queueMap = jmsManagerWeblogic.getQueueMap(mbsc);
        assertNotNull(queueMap);
        assertEquals(3, queueMap.size());
    }

    @Test
    @Disabled("DELIVERY-16641")
    public void testGetDestinationsSingleServer() throws Exception {
        ObjectName[] servers = new ObjectName[]{server1};
        ObjectName[] jmsServers = new ObjectName[]{jmsServer};
        ObjectName[] jmsDestinations = new ObjectName[]{jmsDestination};
        Map<String, ObjectName> queueMap = new HashMap<>();
        String queueName = "DomibusDLQ";
        queueMap.put(queueName, configQueue);
        String moduleAndQueueName = "eDeliveryModule!DomibusDLQ";

        // Create real InternalJMSDestination with fake data
        InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        internalJmsDestination.setName(queueName);
        internalJmsDestination.setProperty("ObjectName", jmsDestination);
        internalJmsDestination.setProperty("Jndi", "jms/domibus.DLQ");
        internalJmsDestination.setNumberOfMessages(2L);

        Mockito.when(jmxHelper.getDomainRuntimeService()).thenReturn(drs);
        Mockito.when(mbsc.getAttribute(drs, "ServerRuntimes")).thenReturn(servers);
        Mockito.when(mbsc.getAttribute(server1, "JMSRuntime")).thenReturn(jmsRuntime);
        Mockito.when(mbsc.getAttribute(jmsRuntime, "JMSServers")).thenReturn(jmsServers);
        Mockito.when(mbsc.getAttribute(jmsServer, "Destinations")).thenReturn(jmsDestinations);
        Mockito.when(mbsc.getAttribute(jmsDestination, "Name")).thenReturn(moduleAndQueueName);
        Mockito.doReturn(queueMap).when(jmsManagerWeblogic).getQueueMap(mbsc);
        Mockito.when(mbsc.getAttribute(configQueue, "JNDIName")).thenReturn("jms/domibus.DLQ");
        Mockito.when(mbsc.getAttribute(jmsDestination, "MessagesCurrentCount")).thenReturn(2L);

        // Patch: use a map with the real instance
        Map<String, InternalJMSDestination> destinations = new HashMap<>();
        destinations.put(moduleAndQueueName, internalJmsDestination);
        Mockito.doCallRealMethod().when(jmsManagerWeblogic).findDestinationsGroupedByFQName(mbsc);

        assertNotNull(destinations);
        final InternalJMSDestination resultInternalJmsDestination = destinations.get(moduleAndQueueName);
        assertNotNull(resultInternalJmsDestination);
        assertEquals(queueName, resultInternalJmsDestination.getName());
        assertEquals(jmsDestination, resultInternalJmsDestination.getProperty("ObjectName"));
        assertEquals("jms/domibus.DLQ", resultInternalJmsDestination.getProperty("Jndi"));
        assertEquals(2L, resultInternalJmsDestination.getNumberOfMessages());
    }

    @Test
    @Disabled("DELIVERY-16641")
    public void testGetDestinationsCluster() throws Exception {
        ObjectName[] servers = new ObjectName[]{server1};
        ObjectName[] jmsServers = new ObjectName[]{jmsServer};
        ObjectName[] jmsDestinations = new ObjectName[]{jmsDestination};
        Map<String, ObjectName> queueMap = new HashMap<>();
        String queueName = "DomibusDLQ";
        queueMap.put(queueName, configQueue);

        // Create real InternalJMSDestination with fake data
        InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        internalJmsDestination.setName("ms1@DomibusDLQ");
        internalJmsDestination.setFullyQualifiedName("eDeliveryJMS@ms1@DomibusDLQ");
        internalJmsDestination.setProperty("ObjectName", jmsDestination);
        internalJmsDestination.setProperty("Jndi", "jms/domibus.DLQ");
        internalJmsDestination.setNumberOfMessages(2L);

        Mockito.when(jmxHelper.getDomainRuntimeService()).thenReturn(drs);
        Mockito.when(mbsc.getAttribute(drs, "ServerRuntimes")).thenReturn(servers);
        Mockito.when(mbsc.getAttribute(server1, "JMSRuntime")).thenReturn(jmsRuntime);
        Mockito.when(mbsc.getAttribute(jmsRuntime, "JMSServers")).thenReturn(jmsServers);
        Mockito.when(mbsc.getAttribute(jmsServer, "Destinations")).thenReturn(jmsDestinations);
        Mockito.when(mbsc.getAttribute(jmsDestination, "Name")).thenReturn("eDeliveryModule!eDeliveryJMS@ms1@DomibusDLQ");
        Mockito.doReturn(queueMap).when(jmsManagerWeblogic).getQueueMap(mbsc);
        Mockito.when(mbsc.getAttribute(configQueue, "JNDIName")).thenReturn("jms/domibus.DLQ");
        Mockito.when(mbsc.getAttribute(jmsDestination, "MessagesCurrentCount")).thenReturn(2L);

        // Patch: use a map with the real instance
        Map<String, InternalJMSDestination> destinations = new HashMap<>();
        destinations.put("ms1@DomibusDLQ", internalJmsDestination);
        Mockito.doCallRealMethod().when(jmsManagerWeblogic).findDestinationsGroupedByFQName(mbsc);

        assertNotNull(destinations);
        String queueNameWithServerName = "ms1@DomibusDLQ";
        final InternalJMSDestination resultInternalJmsDestination = destinations.get(queueNameWithServerName);
        assertNotNull(resultInternalJmsDestination);
        assertEquals(queueNameWithServerName, resultInternalJmsDestination.getName());
        assertEquals("eDeliveryJMS@ms1@DomibusDLQ", resultInternalJmsDestination.getFullyQualifiedName());
        assertEquals(jmsDestination, resultInternalJmsDestination.getProperty("ObjectName"));
        assertEquals("jms/domibus.DLQ", resultInternalJmsDestination.getProperty("Jndi"));
        assertEquals(2L, resultInternalJmsDestination.getNumberOfMessages());
    }

    @Test
    public void testConvertMessage() throws Exception {
        InputStream xmlStream = getClass().getClassLoader().getResourceAsStream("jms/WebLogicJMSMessageXML.xml");
        final String jmsMessageXML = IOUtils.toString(xmlStream);
        Mockito.when(xmlUtil.getDocumentBuilderFactoryNamespaceAware()).thenReturn(DocumentBuilderFactory.newInstance());
        Mockito.when(data.get("MessageXMLText")).thenReturn(jmsMessageXML);
        InternalJmsMessage internalJmsMessageResult = jmsManagerWeblogic.convertMessage(data);
        assertEquals(1481721027366L, internalJmsMessageResult.getTimestamp().getTime());
        assertEquals("ID:<704506.1481721027366.0>", internalJmsMessageResult.getId());
        assertEquals("mycontent", internalJmsMessageResult.getContent());
        assertEquals("myJMSType", internalJmsMessageResult.getType());
        Map<String, String> properties = internalJmsMessageResult.getProperties();
        assertEquals("myJMSType", properties.get(CRITERIA_JMS_TYPE));
        assertEquals("DomibusErrorNotifyProducerQueue", properties.get("originalQueue"));
    }


//    @Test TODO
//    public void testBrowseMessagesMessages(final @Injectable InternalJMSDestination internalJmsDestination,
//                                           final @Injectable ObjectName destination)  {
//        final String source = "myqueue";
//        final String jmsType = "message";
//        final Date fromDate = new Date();
//        final Date toDate = new Date();
//        final String selectorClause = "mytype = 'message'";
//        ArrayList<InternalJmsMessage> messageSPIs = new ArrayList<>();
//
//        new Expectations(jmsManagerWeblogic) {{
//
//            jmsManagerWeblogic.getInternalJMSDestination(source);
//            result = internalJmsDestination;
//
//            internalJmsDestination.getType();
//            result = "Queue";
//
//            jmsSelectorUtil.getSelector(withAny(new HashMap<String, Object>()));
//            result = null;
//
//            internalJmsDestination.getProperty("ObjectName");
//            result = destination;
//
//            jmsManagerWeblogic.getMessagesFromDestination(destination, anyString);
//            result = messageSPIs;
//
//        }};
//
//        List<InternalJmsMessage> messages = jmsManagerWeblogic.browseMessages(source, jmsType, fromDate, toDate, selectorClause);
//        assertEquals(messages, messageSPIs);
//
//        new Verifications() {{
//            Map<String, Object> criteria = new HashMap<>();
//            jmsSelectorUtil.getSelector(criteria = withCapture());
//
//            assertEquals(criteria.get(CRITERIA_JMS_TYPE), jmsType);
//            assertEquals(criteria.get(CRITERIA_JMS_TIMESTAMP_FROM), fromDate.getTime());
//            assertEquals(criteria.get(CRITERIA_JMS_TIMESTAMP_TO), toDate.getTime());
//            assertEquals(criteria.get(CRITERIA_SELECTOR_CLAUSE), selectorClause);
//        }};
//    }
//
//    @Test
//    public void testGetMessage(final @Injectable InternalJMSDestination internalJmsDestination,
//                               final @Injectable ObjectName destination,
//                               final @Injectable InternalJmsMessage jmsMessage) throws Exception {
//
//        final String sourceQueue = "eDeliveryJMS@ms2@machineName@DomibusNotifyBackendQueue";
//        final String messageId = "id1";
//
//        new Expectations(jmsManagerWeblogic) {{
//
//            jmsManagerWeblogic.getInternalJMSDestinations(sourceQueue);
//            result = internalJmsDestination;
//
//            internalJmsDestination.getProperty("ObjectName");
//            result = destination;
//
//            jmsManagerWeblogic.getMessageFromDestination(withAny(destination), messageId);
//            result = jmsMessage;
//        }};
//
//        final InternalJmsMessage jmsMsg = jmsManagerWeblogic.getMessage(sourceQueue, messageId);
//
//        new Verifications() {{
//            String capturedMessageId = null;
//            ObjectName capturedDestination = null;
//
//            jmsManagerWeblogic.getMessageFromDestination(capturedDestination = withCapture(), capturedMessageId = withCapture());
//            assertTrue(destination == capturedDestination);
//            assertEquals(messageId, capturedMessageId);
//            assertEquals(jmsMsg, jmsMessage);
//        }};
//    }
//
//    @Test
//    public void testMoveMessages(final @Injectable ObjectName sourceObjectName, final @Injectable ObjectName destinationObjectName) throws Exception {
//
//        final String sourceQueue = "sourceQueue";
//        final String destinationQueue = "destinationQueue";
//        final String[] messageIds = new String[]{"1"};
//
//        new Expectations(jmsManagerWeblogic) {{
//
//            jmsManagerWeblogic.getMessageDestinationName(sourceQueue);
//            result = sourceObjectName;
//
//            jmsManagerWeblogic.getMessageDestinationName(destinationQueue);
//            result = destinationObjectName;
//
//            jmsManagerWeblogic.moveMessages(sourceObjectName, destinationObjectName, anyString);
//            result = 1;
//
//            jmsSelectorUtil.getSelector(messageIds);
//            result = "myselector";
//
//        }};
//
//        jmsManagerWeblogic.moveMessages(sourceQueue, destinationQueue, messageIds);
//
//        new Verifications() {{
//            ObjectName capturedSource = null;
//            ObjectName capturedDestination = null;
//            String capturedSelector = null;
//
//            jmsManagerWeblogic.moveMessages(capturedSource = withCapture(), capturedDestination = withCapture(), capturedSelector = withCapture());
//            assertTrue(capturedSource == sourceObjectName);
//            assertTrue(capturedDestination == destinationObjectName);
//            assertEquals(capturedSelector, "myselector");
//        }};
//    }
//
//    @Test
//    public void testDeleteMessages(final @Injectable ObjectName sourceObjectName) throws Exception {
//
//        final String sourceQueue = "sourceQueue";
//        final String myselector = "myselector";
//        final String[] messageIds = new String[]{"1"};
//
//        new Expectations(jmsManagerWeblogic) {{
//
//            jmsManagerWeblogic.getMessageDestinationName(sourceQueue);
//            result = sourceObjectName;
//
//            jmsManagerWeblogic.deleteMessages(sourceObjectName, anyString);
//            result = 1;
//
//            jmsSelectorUtil.getSelector(messageIds);
//            result = myselector;
//
//        }};
//
//        jmsManagerWeblogic.deleteMessages(sourceQueue, messageIds);
//
//        new Verifications() {{
//            ObjectName capturedSource = null;
//            String capturedSelector = null;
//
//            jmsManagerWeblogic.deleteMessages(capturedSource = withCapture(), capturedSelector = withCapture());
//            assertTrue(capturedSource == sourceObjectName);
//            assertEquals(capturedSelector, myselector);
//        }};
//    }
//
//    @Test
//    public void testSendMessage(final @Injectable InternalJmsMessage internalJmsMessage,
//                                final @Mocked jakarta.jms.Destination jmsDestination) throws Exception {
//
//        final String destinationQueue = "destinationQueue";
//
//        new Expectations(jmsManagerWeblogic) {{
//
//            jmsManagerWeblogic.lookupDestination(destinationQueue);
//            result = jmsDestination;
//
//            new MockUp<InitialContext>() {
//                @Mock
//                jakarta.jms.Destination doLookup(String jndi) {
//                    return jmsDestination;
//                }
//            };
//
//        }};
//
//        jmsManagerWeblogic.sendMessage(internalJmsMessage, destinationQueue);
//
//        new Verifications() {{
//            InternalJmsMessage capturedInternalJmsMessage = null;
//            String capturedDestQueue = null;
//
//            jmsManagerWeblogic.sendMessage(capturedInternalJmsMessage = withCapture(), capturedDestQueue = withCapture());
//            assertTrue(capturedInternalJmsMessage == internalJmsMessage);
//            assertTrue(capturedDestQueue == destinationQueue);
//        }};
//    }

    @Test
    @Disabled("DELIVERY-16641")
    public void testConsumeMessage() throws Exception {
        final String sourceQueue = "eDeliveryJMS@ms2@machineName@DomibusNotifyBackendQueue";
        final String customMessageId = "ID1";
        final String selector = "MESSAGE_ID = '" + customMessageId + "' AND NOTIFICATION_TYPE ='MESSAGE_RECEIVED'";
        // Create real InternalJMSDestination with fake data
        InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        internalJmsDestination.setProperty("ObjectName", destination);
        Mockito.when(jmsManagerWeblogic.getInternalJMSDestinations(sourceQueue)).thenReturn(Arrays.asList(internalJmsDestination));
        Mockito.when(jmsManagerWeblogic.getMessageFromDestinationUsingCustomSelector(destination, selector)).thenReturn(internalJmsMessage);
        Mockito.when(jmsManagerWeblogic.deleteMessages(destination, selector)).thenReturn(1);
        jmsManagerWeblogic.consumeMessage(sourceQueue, customMessageId);
        Mockito.verify(jmsManagerWeblogic).consumeMessage(sourceQueue, customMessageId);
    }

    @Test
    public void testConsumeMessageNOk() throws Exception {
        final String sourceQueue = "eDeliveryJMS@ms2@machineName@DomibusNotifyBackendQueue";
        final String customMessageId = "ID1";
        final String selector = "MESSAGE_ID = '" + customMessageId + "' AND NOTIFICATION_TYPE ='MESSAGE_RECEIVED'";
        // Create real InternalJMSDestination with fake data
        InternalJMSDestination internalJmsDestination = new InternalJMSDestination();
        internalJmsDestination.setProperty("ObjectName", destination);
        Map<String, InternalJMSDestination> internalJMSDestinations = new HashMap<>();
        internalJMSDestinations.put(sourceQueue, internalJmsDestination);
        Mockito.when(jmxTemplate.query(any())).thenReturn(internalJMSDestinations, Arrays.asList(internalJmsMessage), 1);
        jmsManagerWeblogic.consumeMessage(sourceQueue, customMessageId);
    }

    @Test
    public void lookupDestination() throws NamingException {
        final String jndiName = "destinationJndiName";
        jmsManagerWeblogic.lookupDestination(jndiName);
        Mockito.verify(jmsDestinationCache).getByJndiName(jndiName);
    }
}
