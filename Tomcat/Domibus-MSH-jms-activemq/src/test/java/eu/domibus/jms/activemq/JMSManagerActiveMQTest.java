package eu.domibus.jms.activemq;

import eu.domibus.api.jms.JMSDestinationHelper;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.jms.spi.InternalJMSDestination;
import eu.domibus.jms.spi.InternalJMSException;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.jms.spi.helper.JMSSelectorUtil;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.jmx.BrokerViewMBean;
import org.apache.activemq.broker.jmx.QueueViewMBean;
import org.junit.jupiter.api.Disabled;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.jms.core.JmsOperations;

import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.openmbean.CompositeData;
import javax.management.openmbean.CompositeDataSupport;
import java.util.*;

import static eu.domibus.jms.activemq.InternalJMSManagerActiveMQ.JMS_CORRELATION_ID;
import static eu.domibus.jms.spi.InternalJMSConstants.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class JMSManagerActiveMQTest {
    @InjectMocks
    private InternalJMSManagerActiveMQ jmsManagerActiveMQ;
    @Mock
    private MBeanServerConnection mBeanServerConnection;
    @Mock
    private BrokerViewMBean brokerViewMBean;
    @Mock
    private JMSDestinationHelper jmsDestinationHelper;
    @Mock
    private JmsOperations jmsOperations;
    @Mock
    private JmsOperations jmsSender;
    @Mock
    private JMSSelectorUtil jmsSelectorUtil;
    @Mock
    private BrokerService brokerService;
    @Mock
    private AuthUtils authUtils;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private ServerInfoService serverInfoService;
    @Mock
    private DomibusJMSActiveMQConnectionManager domibusJMSActiveMQConnectionManager;

    @Test
    public void testGetDestinations() {
        ObjectName objectName1 = Mockito.mock(ObjectName.class);
        ObjectName objectName2 = Mockito.mock(ObjectName.class);
        QueueViewMBean queueMbean1 = Mockito.mock(QueueViewMBean.class);
        QueueViewMBean queueMbean2 = Mockito.mock(QueueViewMBean.class);
        InternalJMSDestination internalJmsDestination1 = Mockito.mock(InternalJMSDestination.class);
        InternalJMSDestination internalJmsDestination2 = Mockito.mock(InternalJMSDestination.class);

        Map<String, ObjectName> objectNameMap = new HashMap<>();
        objectNameMap.put("queue1", objectName1);
        objectNameMap.put("queue2", objectName2);

        InternalJMSManagerActiveMQ spyManager = Mockito.spy(jmsManagerActiveMQ);
        Mockito.doReturn(objectNameMap).when(spyManager).getQueueMap();
        Mockito.doReturn(queueMbean1).when(domibusJMSActiveMQConnectionManager).getQueueViewMBean(objectName1);
        Mockito.doReturn(queueMbean2).when(domibusJMSActiveMQConnectionManager).getQueueViewMBean(objectName2);
        Mockito.doReturn(internalJmsDestination1).when(spyManager).createInternalJmsDestination(queueMbean1);
        Mockito.doReturn(internalJmsDestination2).when(spyManager).createInternalJmsDestination(queueMbean2);
        Mockito.when(queueMbean1.getName()).thenReturn("queueMbean1");
        Mockito.when(queueMbean2.getName()).thenReturn("queueMbean2");

        Map<String, InternalJMSDestination> destinations = spyManager.findDestinationsGroupedByFQName();

        assertNotNull(destinations);
        assertEquals(2, destinations.size());
        assertEquals(internalJmsDestination1, destinations.get("queueMbean1"));
        assertEquals(internalJmsDestination2, destinations.get("queueMbean2"));
    }

    @Test
    public void testCreateJmsDestinationSPI() {
        QueueViewMBean queueMbean = Mockito.mock(QueueViewMBean.class);
        Mockito.when(queueMbean.getName()).thenReturn("queueMbean1");
        Mockito.when(jmsDestinationHelper.isInternal("queueMbean1")).thenReturn(true);
        Mockito.when(queueMbean.getQueueSize()).thenReturn(5L);

        InternalJMSDestination internalJmsDestination = jmsManagerActiveMQ.createInternalJmsDestination(queueMbean);
        assertEquals(internalJmsDestination.getName(), queueMbean.getName());
        assertEquals(internalJmsDestination.isInternal(), jmsDestinationHelper.isInternal(queueMbean.getName()));
        assertEquals(internalJmsDestination.getType(), InternalJMSDestination.QUEUE_TYPE);
        assertEquals(internalJmsDestination.getNumberOfMessages(), queueMbean.getQueueSize());
    }

    @Test
    public void testBrowseMessages() throws Exception {
        final String source = "myqueue";
        final String jmsType = "message";
        final Date fromDate = new Date();
        final Date toDate = new Date();
        final String selectorClause = "mytype = 'message'";

        InternalJMSDestination selectedDestination = Mockito.mock(InternalJMSDestination.class);
        QueueViewMBean queueMbean = Mockito.mock(QueueViewMBean.class);
        CompositeData[] compositeDatas = Mockito.mock(CompositeData[].class);
        List<InternalJmsMessage> messageSPIs = new ArrayList<>();

        Map<String, InternalJMSDestination> destinationsMap = new HashMap<>();
        destinationsMap.put(source, selectedDestination);

        Mockito.when(jmsManagerActiveMQ.findDestinationsGroupedByFQName()).thenReturn(destinationsMap);
        Mockito.when(selectedDestination.getType()).thenReturn("Queue");
        Mockito.when(jmsSelectorUtil.getSelector(Mockito.anyMap())).thenReturn(null);
        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(source)).thenReturn(queueMbean);
        Mockito.when(queueMbean.browse(Mockito.anyString())).thenReturn(compositeDatas);
        Mockito.when(jmsManagerActiveMQ.convertCompositeData(compositeDatas)).thenReturn(messageSPIs);

        List<InternalJmsMessage> messages = jmsManagerActiveMQ.browseMessages(source, jmsType, fromDate, toDate, selectorClause);
        assertEquals(messages, messageSPIs);

        // ArgumentCaptor for criteria
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<Map<String, Object>> criteriaCaptor = org.mockito.ArgumentCaptor.forClass(Map.class);
        Mockito.verify(jmsSelectorUtil).getSelector(criteriaCaptor.capture());
        Map<String, Object> criteria = criteriaCaptor.getValue();
        assertEquals(criteria.get(CRITERIA_JMS_TYPE), jmsType);
        assertEquals(criteria.get(CRITERIA_JMS_TIMESTAMP_FROM), fromDate.getTime());
        assertEquals(criteria.get(CRITERIA_JMS_TIMESTAMP_TO), toDate.getTime());
        assertEquals(criteria.get(CRITERIA_SELECTOR_CLAUSE), selectorClause);
        Mockito.verify(domibusJMSActiveMQConnectionManager).getQueueViewMBean(source);
        Mockito.verify(queueMbean).browse(Mockito.anyString());
        Mockito.verify(jmsManagerActiveMQ).convertCompositeData(compositeDatas);
    }

    @Test
    public void testConvertCompositeData() {
        CompositeData data = Mockito.mock(CompositeData.class);
        CompositeDataSupport dataSupport1 = Mockito.mock(CompositeDataSupport.class);
        CompositeDataSupport dataSupport2 = Mockito.mock(CompositeDataSupport.class);
        CompositeDataSupport dataSupport3 = Mockito.mock(CompositeDataSupport.class);
        final String jmsType = "mytype";
        final Date jmsTimestamp = new Date();
        final String jmsId1 = "jmsId1";
        final String jmsCorrelationId = "theCorrelationId";
        final String textMessage = "textmessage";

        Map<String, CompositeDataSupport> stringProperties = new HashMap<>();
        stringProperties.put("1", dataSupport1);
        stringProperties.put("2", dataSupport2);
        Map<String, CompositeDataSupport> intProperties = new HashMap<>();
        intProperties.put("3", dataSupport3);

        Mockito.doReturn(jmsType).when(jmsManagerActiveMQ).getCompositeValue(data, CRITERIA_JMS_TYPE);
        Mockito.doReturn(jmsTimestamp).when(jmsManagerActiveMQ).getCompositeValue(data, "JMSTimestamp");
        Mockito.doReturn(jmsId1).when(jmsManagerActiveMQ).getCompositeValue(data, "JMSMessageID");
        Mockito.doReturn(jmsCorrelationId).when(jmsManagerActiveMQ).getCompositeValue(data, JMS_CORRELATION_ID);
        Mockito.doReturn(textMessage).when(jmsManagerActiveMQ).getCompositeValue(data, "Text");

        Set<String> allPropertyNames = new HashSet<>(Arrays.asList("JMSProp1", "StringProperties", "IntProperties"));
        Mockito.when(data.getCompositeType()).thenReturn(Mockito.mock(javax.management.openmbean.CompositeType.class));
        Mockito.when(data.getCompositeType().keySet()).thenReturn(allPropertyNames);
        Mockito.when(data.get("JMSProp1")).thenReturn("JMSValue1");
        Mockito.when(data.get("StringProperties")).thenReturn(stringProperties);
        Mockito.when(data.get("IntProperties")).thenReturn(intProperties);

        Mockito.when(dataSupport1.get("key")).thenReturn("key1");
        Mockito.when(dataSupport1.get("value")).thenReturn("value1");
        Mockito.when(dataSupport2.get("key")).thenReturn("key2");
        Mockito.when(dataSupport2.get("value")).thenReturn("value2");
        Mockito.when(dataSupport3.get("key")).thenReturn("intKey");
        Mockito.when(dataSupport3.get("value")).thenReturn(5);

        InternalJmsMessage internalJmsMessage = jmsManagerActiveMQ.convertCompositeData(data);

        assertEquals(jmsType, internalJmsMessage.getType());
        assertEquals(jmsTimestamp, internalJmsMessage.getTimestamp());
        assertEquals(jmsId1, internalJmsMessage.getId());
        assertEquals(jmsCorrelationId, internalJmsMessage.getJmsCorrelationId());
        assertEquals(textMessage, internalJmsMessage.getContent());

        Map<String, String> properties = internalJmsMessage.getProperties();
        assertEquals(4, properties.size());
        assertEquals("value1", properties.get("key1"));
        assertEquals("value2", properties.get("key2"));
        assertEquals("JMSValue1", properties.get("JMSProp1"));
        assertEquals("5", properties.get("intKey"));
    }

    @Test
    public void testConvertCompositeDataArray() {
        CompositeData data1 = Mockito.mock(CompositeData.class);
        InternalJmsMessage internalJmsMessage1 = Mockito.mock(InternalJmsMessage.class);
        CompositeData[] compositeDatas = new CompositeData[]{data1};

        Mockito.when(jmsManagerActiveMQ.convertCompositeData(data1)).thenReturn(internalJmsMessage1);

        final List<InternalJmsMessage> internalJmsMessages = jmsManagerActiveMQ.convertCompositeData(compositeDatas);
        assertNotNull(internalJmsMessages);
        assertEquals(1, internalJmsMessages.size());
        assertEquals(internalJmsMessage1, internalJmsMessages.iterator().next());
    }

    @Test
    public void testConvertCompositeDataArrayWhenAMessageCannotBeConverted() {
        CompositeData data1 = Mockito.mock(CompositeData.class);
        CompositeData data2 = Mockito.mock(CompositeData.class);
        InternalJmsMessage internalJmsMessage1 = Mockito.mock(InternalJmsMessage.class);
        CompositeData[] compositeDatas = new CompositeData[]{data1, data2};

        Mockito.when(jmsManagerActiveMQ.convertCompositeData(data1)).thenThrow(new RuntimeException("Simulating a message conversion error"));
        Mockito.when(jmsManagerActiveMQ.convertCompositeData(data2)).thenReturn(internalJmsMessage1);

        final List<InternalJmsMessage> internalJmsMessages = jmsManagerActiveMQ.convertCompositeData(compositeDatas);
        assertNotNull(internalJmsMessages);
        assertEquals(1, internalJmsMessages.size());
        assertEquals(internalJmsMessage1, internalJmsMessages.iterator().next());
    }

    @Test
    public void testDeleteMessages() throws Exception {
        final String myqueue = "myqueue";
        final String[] messageIds = new String[]{"id1", "id2"};
        QueueViewMBean queueMbean = Mockito.mock(QueueViewMBean.class);
        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(myqueue)).thenReturn(queueMbean);

        jmsManagerActiveMQ.deleteMessages(myqueue, messageIds);

        org.mockito.ArgumentCaptor<String[]> captor = org.mockito.ArgumentCaptor.forClass(String[].class);
        Mockito.verify(jmsSelectorUtil).getSelector(captor.capture());
        assertArrayEquals(messageIds, captor.getValue());
        Mockito.verify(queueMbean).removeMatchingMessages(Mockito.anyString());
    }

    @Test
    public void testMoveMessages() throws Exception {
        final String source = "sourceQueue";
        final String destination = "destinationQueue";
        final String[] messageIds = new String[]{"id1", "id2"};
        QueueViewMBean queueMbean = Mockito.mock(QueueViewMBean.class);
        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(source)).thenReturn(queueMbean);

        jmsManagerActiveMQ.moveMessages(source, destination, messageIds);

        org.mockito.ArgumentCaptor<String[]> msgIdsCaptor = org.mockito.ArgumentCaptor.forClass(String[].class);
        Mockito.verify(jmsSelectorUtil).getSelector(msgIdsCaptor.capture());
        assertArrayEquals(messageIds, msgIdsCaptor.getValue());

        org.mockito.ArgumentCaptor<String> destCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        Mockito.verify(queueMbean).moveMatchingMessagesTo(Mockito.anyString(), destCaptor.capture());
        assertEquals(destination, destCaptor.getValue());
    }

    @Test
    public void testGetMessage() throws Exception {
        final String myqueue = "myqueue";
        final String messageId = "id1";
        QueueViewMBean queueMbean = Mockito.mock(QueueViewMBean.class);
        CompositeData compositeData = Mockito.mock(CompositeData.class);
        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(myqueue)).thenReturn(queueMbean);
        Mockito.when(queueMbean.getMessage(messageId)).thenReturn(compositeData);
        Mockito.doNothing().when(jmsManagerActiveMQ).convertCompositeData(Mockito.any(CompositeData.class));

        jmsManagerActiveMQ.getMessage(myqueue, messageId);

        Mockito.verify(queueMbean).getMessage(messageId);
        Mockito.verify(jmsManagerActiveMQ).convertCompositeData(compositeData);
    }

    @Test
    public void testConsumeMessage() throws Exception {
        final String source = "sourceQueue";
        final String messageId = "id1";
        QueueViewMBean queueViewMBean = Mockito.mock(QueueViewMBean.class);
        final InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        internalJmsMessage.setId("thisId");
        final List<InternalJmsMessage> messageList = new ArrayList<>();
        messageList.add(internalJmsMessage);

        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(source)).thenReturn(queueViewMBean);
        Mockito.when(jmsManagerActiveMQ.getMessagesFromDestination(Mockito.eq(source), Mockito.anyString())).thenReturn(messageList);

        final InternalJmsMessage internalJmsMessageResult = jmsManagerActiveMQ.consumeMessage(source, messageId);
        assertEquals(internalJmsMessage, internalJmsMessageResult);
    }

    @Test
    public void testConsumeMessageException() {
        final String source = "sourceQueue";
        final String messageId = "id1";
        Mockito.when(domibusJMSActiveMQConnectionManager.getQueueViewMBean(source)).thenThrow(new InternalJMSException());
        try {
            jmsManagerActiveMQ.consumeMessage(source, messageId);
        } catch (InternalJMSException e) {
            assertEquals("Failed to consume message [" + messageId + "] from source [" + source + "]", e.getMessage());
            return;
        }
        fail();
    }
}
