package eu.domibus.core.jms;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.jms.JMSDestination;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.NotificationType;
import eu.domibus.core.audit.AuditService;
import eu.domibus.jms.spi.InternalJMSDestination;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.support.converter.MessageConverter;

import jakarta.jms.JMSException;
import jakarta.jms.Queue;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 3.2
 */
@ExtendWith(MockitoExtension.class)
public class JMSManagerImplTest {

    @Mock
    eu.domibus.core.jms.recovery.JmsRecoveryCapture jmsRecoveryCapture;

    @InjectMocks
    JMSManagerImpl jmsManager;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private MetricRegistry metricRegistry;

    @Mock
    InternalJMSManager internalJmsManager;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    JMSDestinationMapper jmsDestinationMapper;

    @Mock
    JMSMessageMapper jmsMessageMapper;

    @Mock
    AuditService auditService;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    AuthUtils authUtils;

    @Mock
    private MessageConverter messageConverter;

    @Mock
    private JmsTemplate jsonJmsTemplate;

    @Mock
    private DomainService domainService;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void testGetDestinations() {
        final Map<String, InternalJMSDestination> destinations = new HashMap<>();
        when(internalJmsManager.findDestinationsGroupedByFQName()).thenReturn(destinations);
        jmsManager.getDestinations();
        verify(jmsDestinationMapper, times(1)).convert(destinations);
    }

    @Test
    public void testGetMessage() {
        final String source = "source";
        final String messageId = "messageId";
        final InternalJmsMessage internalJmsMessage = new InternalJmsMessage();
        when(internalJmsManager.getMessage(source, messageId)).thenReturn(internalJmsMessage);
        jmsManager.getMessage(source, messageId);
        verify(jmsMessageMapper, times(1)).convert(internalJmsMessage);
    }

    @Test
    public void testSendMessageToQueue() {
        final JmsMessage message = new JmsMessage();
        final InternalJmsMessage messageSPI = new InternalJmsMessage();
        when(jmsMessageMapper.convert(message)).thenReturn(messageSPI);
        jmsManager.sendMessageToQueue(message, "myqueue");
        verify(jmsMessageMapper, times(1)).convert(message);
        verify(internalJmsManager).sendMessage(messageSPI, "myqueue");
        assertEquals("myqueue", message.getProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
    }

    @Test
    public void testSendMessageToJmsQueue() throws JMSException {
        final JmsMessage message = new JmsMessage();
        Queue queue = mock(Queue.class);
        doCallRealMethod().when(jmsMessageMapper).convert(message);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(DomainService.DEFAULT_DOMAIN);
        when(queue.getQueueName()).thenReturn("myqueue");

        jmsManager.sendMessageToQueue(message, queue);

        verify(jmsMessageMapper, times(1)).convert(message);
        ArgumentCaptor<InternalJmsMessage> captured = ArgumentCaptor.forClass(InternalJmsMessage.class);
        var order = inOrder(jmsRecoveryCapture, internalJmsManager);
        order.verify(jmsRecoveryCapture).captureMessage(captured.capture(), eq(queue));
        order.verify(internalJmsManager).sendMessage(same(captured.getValue()), eq(queue));
        verifyNoMoreInteractions(jmsRecoveryCapture);
        assertEquals(InternalJmsMessage.MessageType.TEXT_MESSAGE, captured.getValue().getMessageType());
        assertEquals("myqueue", captured.getValue().getProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
        assertEquals(DomainService.DEFAULT_DOMAIN.getCode(), captured.getValue().getProperty(MessageConstants.DOMAIN));
        assertEquals("myqueue", message.getProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE));
    }

    @Test
    public void testSendMapMessageToJmsQueueCapturesBeforeSending() throws JMSException {
        final JmsMessage message = new JmsMessage();
        final InternalJmsMessage messageSPI = new InternalJmsMessage();
        Queue queue = mock(Queue.class);
        when(jmsMessageMapper.convert(message)).thenReturn(messageSPI);
        when(queue.getQueueName()).thenReturn("myqueue");

        jmsManager.sendMapMessageToQueue(message, queue);

        var order = inOrder(jmsRecoveryCapture, internalJmsManager);
        order.verify(jmsRecoveryCapture).captureMessage(messageSPI, queue);
        order.verify(internalJmsManager).sendMessage(messageSPI, queue);
        assertEquals(InternalJmsMessage.MessageType.MAP_MESSAGE, messageSPI.getMessageType());
        verifyNoMoreInteractions(jmsRecoveryCapture);
    }

    @Test
    public void testSendMessageToJmsQueueWithCustomSenderCapturesBeforeSending() throws JMSException {
        final JmsMessage message = new JmsMessage();
        final InternalJmsMessage messageSPI = new InternalJmsMessage();
        Queue queue = mock(Queue.class);
        JmsOperations customSender = mock(JmsOperations.class);
        when(jmsMessageMapper.convert(message)).thenReturn(messageSPI);
        when(queue.getQueueName()).thenReturn("myqueue");

        jmsManager.sendMessageToQueue(message, queue, InternalJmsMessage.MessageType.TEXT_MESSAGE, customSender);

        var order = inOrder(jmsRecoveryCapture, internalJmsManager);
        order.verify(jmsRecoveryCapture).captureMessage(messageSPI, queue, customSender);
        order.verify(internalJmsManager).sendMessage(messageSPI, queue, customSender);
        assertEquals(InternalJmsMessage.MessageType.TEXT_MESSAGE, messageSPI.getMessageType());
        verifyNoMoreInteractions(jmsRecoveryCapture);
    }

    @Test
    public void testDeleteMessages() {
        final String source = "myqueue";
        final String[] messageIds = new String[]{"1", "2"};
        List<JMSMessageDomainDTO> jmsMessageIDDomains = new ArrayList<>();
        jmsMessageIDDomains.add(new JMSMessageDomainDTO("1", "domain1"));
        jmsMessageIDDomains.add(new JMSMessageDomainDTO("2", "domain2"));
        JMSManagerImpl spyManager = spy(jmsManager);
        doReturn(jmsMessageIDDomains).when(spyManager).getJMSMessageDomain(source, messageIds);
        when(internalJmsManager.deleteMessages(source, messageIds)).thenReturn(2);
        spyManager.deleteMessages(source, messageIds);
        verify(internalJmsManager).deleteMessages(source, messageIds);
        verify(auditService).addJmsMessageDeletedAudit("1", source, "domain1");
        verify(auditService).addJmsMessageDeletedAudit("2", source, "domain2");
    }

    @Test
    public void testMoveMessages_ok() {
        final String source = "myqueue";
        final String destination = "destinationQueue";
        final String[] messageIds = new String[]{"1", "2"};
        List<JMSMessageDomainDTO> jmsMessageIDDomains = new ArrayList<>();
        final String domain1 = "domain1";
        jmsMessageIDDomains.add(new JMSMessageDomainDTO("1", domain1));
        final String domain2 = "domain2";
        jmsMessageIDDomains.add(new JMSMessageDomainDTO("2", domain2));
        JMSManagerImpl spyManager = spy(jmsManager);
        JMSDestination jmsDestination = mock(JMSDestination.class);
        doReturn(jmsDestination).when(spyManager).getValidJmsDestination(destination);
        doNothing().when(spyManager).validateMessagesMove(eq(source), any(), eq(messageIds));
        doReturn(jmsMessageIDDomains).when(spyManager).getJMSMessageDomain(source, messageIds);
        when(internalJmsManager.moveMessages(source, destination, messageIds)).thenReturn(2);
        spyManager.moveMessages(source, destination, messageIds);
        verify(internalJmsManager).moveMessages(source, destination, messageIds);
        verify(auditService).addJmsMessageMovedAudit("1", source, destination, domain1);
        verify(auditService).addJmsMessageMovedAudit("2", source, destination, domain2);
    }

    @Test
    public void test_retrieveDomainFromJMSMessage() {
        final String sourceQueue = "fromQueue";
        final String jmsMessageID = "jmsMessageID";
        JmsMessage jmsMessage = mock(JmsMessage.class);
        when(domibusPropertyProvider.isSingleTenantAware()).thenReturn(false);
        when(jmsManager.getMessage(sourceQueue, jmsMessageID)).thenReturn(jmsMessage);
        when(jmsMessage.getProperty(MessageConstants.DOMAIN)).thenReturn("domain1");
        jmsManager.retrieveDomainFromJMSMessage(sourceQueue, jmsMessageID);
        // No exception means pass
    }

    @Test
    public void testGetDomainSelector_MultiTenant_SuperAdmin() {
        final String selector = "myselector";
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(authUtils.isSuperAdmin()).thenReturn(true);
        assertEquals(selector, jmsManager.getDomainSelector(selector));
    }

    @Test
    public void testGetDomainSelector_MultiTenant_Admin() {
        final String selector = "myselector";
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(domainContextProvider.getCurrentDomain()).thenReturn(new Domain("digit", "digit"));
        assertEquals(selector + " AND DOMAIN ='digit'", jmsManager.getDomainSelector(selector));
    }

    @Test
    public void testGetDomainSelector_MultiTenant_Admin_EmptySelector() {
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(domainContextProvider.getCurrentDomain()).thenReturn(new Domain("digit1", "digit1"));
        assertEquals("DOMAIN ='digit1'", jmsManager.getDomainSelector(null));
    }

    @Test
    public void testJmsQueueInOtherDomain_Domain1Current_QueueDomain2() {
        final String jmsQueueInternalName = "domain2.domibus.backend.jms.outQueue";
        final List<Domain> domains = new ArrayList<>();
        domains.add(DomainService.DEFAULT_DOMAIN);
        Domain domain1 = new Domain();
        domain1.setCode("domain1");
        domain1.setName("Domain1");
        domains.add(domain1);
        Domain domain2 = new Domain();
        domain2.setCode("domain2");
        domain2.setName("Domain2");
        domains.add(domain2);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(domainService.getDomains()).thenReturn(domains);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain1);
        assertTrue(jmsManager.jmsQueueInOtherDomain(jmsQueueInternalName));
    }

    @Test
    public void testJmsQueueInOtherDomain_Domain1Current_QueueDomain1() {
        final String jmsQueueInternalName = "domain1.domibus.backend.jms.outQueue";
        final List<Domain> domains = new ArrayList<>();
        domains.add(DomainService.DEFAULT_DOMAIN);
        Domain domain1 = new Domain();
        domain1.setCode("domain1");
        domain1.setName("Domain1");
        domains.add(domain1);
        Domain domain2 = new Domain();
        domain2.setCode("domain2");
        domain2.setName("Domain2");
        domains.add(domain2);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(domainService.getDomains()).thenReturn(domains);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain1);
        assertFalse(jmsManager.jmsQueueInOtherDomain(jmsQueueInternalName));
    }

    @Test
    public void testJmsQueueInOtherDomain_NonMultitenancy() {
        final String jmsQueueInternalName = "domain1.domibus.backend.jms.outQueue";
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        assertFalse(jmsManager.jmsQueueInOtherDomain(jmsQueueInternalName));
    }

    @Test
    public void sortQueuesInClusterTest() {
        Map<String, JMSDestination> queues = new HashMap<>();
        JMSDestination q1 = new JMSDestination();
        q1.setName("cluster2@queueX");
        queues.put("cluster2@queueX", q1);
        JMSDestination q2 = new JMSDestination();
        q2.setName("cluster2@queueY");
        queues.put("cluster2@queueY", q2);
        JMSDestination q3 = new JMSDestination();
        q3.setName("cluster1@queueX");
        queues.put("cluster1@queueX", q3);
        JMSDestination q4 = new JMSDestination();
        q4.setName("cluster1@queueY");
        queues.put("cluster1@queueY", q4);
        JMSDestination q5 = new JMSDestination();
        q5.setName("queueXY");
        queues.put("queueXY", q5);
        JMSDestination[] sortedValues = jmsManager.sortQueues(queues).values().toArray(new JMSDestination[0]);
        assertEquals("cluster1@queueX", sortedValues[0].getName());
        assertEquals("cluster2@queueX", sortedValues[1].getName());
        assertEquals("cluster1@queueY", sortedValues[3].getName());
        assertEquals("cluster2@queueY", sortedValues[4].getName());
    }

    @Test
    public void listPendingMessages() {
        String queueName = "mysqueue";
        String originalUser = "C1";
        when(authUtils.getOriginalUserWithUnsecureLoginAllowed()).thenReturn(originalUser);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);
        JMSManagerImpl spyManager = spy(jmsManager);
        doReturn(Collections.emptyList()).when(spyManager).getQueueElements(queueName, NotificationType.MESSAGE_RECEIVED, originalUser);
        spyManager.listPendingMessages(queueName);
        // No exception means pass
    }

    @Test
    public void browseQueue() {
        String queueName = "myqueue";
        String originalUser = "C1";
        String selector = "name = value";
        JmsMessage jmsMessage1 = mock(JmsMessage.class);
        JmsMessage jmsMessage2 = mock(JmsMessage.class);
        List<JmsMessage> jmsMessages = new ArrayList<>();
        jmsMessages.add(jmsMessage1);
        jmsMessages.add(jmsMessage2);
        String messageId1 = "msg1";
        String messageId2 = "msg2";
        JMSManagerImpl spyManager = spy(jmsManager);
        doReturn(selector).when(spyManager).getDomainSelector(anyString());
        when(jmsMessage1.getCustomStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(messageId1);
        when(jmsMessage2.getCustomStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(messageId2);
        doReturn(jmsMessages).when(spyManager).browseClusterMessages(queueName, selector);
        Collection<String> messageList = spyManager.browseQueue(queueName, NotificationType.MESSAGE_RECEIVED, originalUser);
        assertEquals(2, messageList.size());
    }

    @Test
    public void removeFromPending() {
        String queueName = "myqueue";
        String messageId = "123";
        JmsMessage message = mock(JmsMessage.class);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);
        when(jmsManager.consumeMessage(queueName, messageId)).thenReturn(message);
        jmsManager.removeFromPending(queueName, messageId);
        // No exception means pass
    }

    @Test
    public void testValidateMessageMove_BlankAndNullIds() {
        String source = "src";
        String destination = "dest1";
        JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(destination);
        String[] messageIds = {"", null};
        assertThrows(RequestValidationException.class, () -> jmsManager.validateMessagesMove(source, jmsDestination, messageIds));
    }

    @Test
    public void testValidateMessageMove_NoIds() {
        String source = "src";
        String destination = "dest1";
        JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(destination);
        String[] messageIds = {};
        assertThrows(RequestValidationException.class, () -> jmsManager.validateMessagesMove(source, jmsDestination, messageIds));
    }

    @Test
    public void testValidateMessageMove_SameDestAsSrc() {
        String source = "src";
        String destination = "src";
        String[] messageIds = {"id1"};
        JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(destination);
        assertThrows(RequestValidationException.class, () -> jmsManager.validateMessagesMove(source, jmsDestination, messageIds));
    }

    @Test
    public void testActionMove_InvalidMsgId() {
        String source = "src";
        String[] messageIds = {"id1"};
        JMSDestination queue1 = mock(JMSDestination.class);
        when(queue1.getName()).thenReturn("domibus.queue1");
        when(internalJmsManager.getMessage(source, "id1")).thenReturn(null);
        assertThrows(RequestValidationException.class, () -> jmsManager.validateMessagesMove(source, queue1, messageIds));
    }

    @Test
    public void testActionMove_DifferentThanOriginalQueue() {
        String source = "src";
        String[] messageIds = {"id1"};
        JMSDestination queue1 = mock(JMSDestination.class);
        InternalJmsMessage msg = mock(InternalJmsMessage.class);
        Map<String, String> getCustomProperties = new HashMap<>();
        getCustomProperties.put("originalQueue", "some other queue");
        when(queue1.getName()).thenReturn("domibus.queue1");
        when(queue1.getFullyQualifiedName()).thenReturn("domibus.queue1");
        when(internalJmsManager.getMessage(source, "id1")).thenReturn(msg);
        when(msg.getCustomProperties()).thenReturn(getCustomProperties);
        assertThrows(RequestValidationException.class, () -> jmsManager.validateMessagesMove(source, queue1, messageIds));
    }

    @Test
    public void test_matchQueue() {
        List<Pair<String, String>> matchingQueueNames = Arrays.asList(
                new ImmutablePair<>("eDeliveryModule!DomibusBusinessMessageOutQueue", "DomibusBusinessMessageOutQueue"),
                new ImmutablePair<>("eDeliveryModule!DomibusBusinessMessageOutQueue", "sv2@DomibusBusinessMessageOutQueue")
        );
        matchingQueueNames.forEach(test -> {
            String originalQueueName = test.getLeft();
            String testQueueName = test.getRight();
            JMSDestination testQueue = new JMSDestination();
            testQueue.setName(testQueueName);
            boolean result = jmsManager.matchQueue(testQueue, originalQueueName);
            assertTrue(result, "[" + testQueueName + "] should match [" + originalQueueName + "]");
        });
        List<Pair<String, String>> notMatchingQueueNames = Arrays.asList(
                new ImmutablePair<>("QueueName", "LongQueueName"),
                new ImmutablePair<>("ABC!Name", "Name@QueueName")
        );
        notMatchingQueueNames.forEach(test -> {
            String originalQueueName = test.getLeft();
            String testQueueName = test.getRight();
            JMSDestination testQueue = new JMSDestination();
            testQueue.setName(testQueueName);
            boolean result = jmsManager.matchQueue(testQueue, originalQueueName);
            assertFalse(result, "[" + testQueueName + "] should not match [" + originalQueueName + "]");
        });
    }
}
