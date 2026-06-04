package eu.domibus.plugin.jms;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.jms.property.JmsPluginPropertyManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JMSPluginQueueServiceTest {

    @InjectMocks
    JMSPluginQueueService jmsPluginQueueService;

    @Mock
    DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    DomainContextExtService domainContextExtService;

    @Mock
    JmsPluginPropertyManager jmsPluginPropertyManager;

    @Mock
    MessageRetriever messageRetriever;

    @Test
    @Disabled("EDELIVERY-16821")
    public void getJMSQueue(@Mock Submission submission) throws MessageNotFoundException {
        String messageId = "123";
        long messageEntityId = 123;
        String service = "myService";
        String action = "myAction";
        String defaultQueueProperty = "domibus.defaultQueue";
        String routingQueuePrefixProperty = "domibus.defaultQueue.routing.";
        String jmsCorrelationId = "myJmsCorrelationId";

        final QueueContext queueContext = new QueueContext(messageId, null, service, action, jmsCorrelationId);
        jmsPluginQueueService.getJMSQueue(queueContext, defaultQueueProperty, routingQueuePrefixProperty);
        {
//            QueueContext queueContext = null;
//            verify(jmsPluginQueueService).getJMSQueue(queueContext = any(), defaultQueueProperty, routingQueuePrefixProperty);

//            verify(Assertions).assertEquals(messageId, queueContext.getMessageId());
//            verify(Assertions).assertEquals(service, queueContext.getService());
//            verify(Assertions).assertEquals(action, queueContext.getAction());
//            verify(Assertions).assertEquals(jmsCorrelationId, queueContext.getJmsCorrelationId());
        }
        verify(jmsPluginQueueService).getJMSQueue(any(QueueContext.class), anyString(), anyString());
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void getQueueValueWithRouting(@Mock QueueContext queueContext,
            @Mock DomainDTO domainDTO) throws MessageNotFoundException {
        String messageId = "123";
        String defaultQueueProperty = "domibus.defaultQueue";
        String routingQueueValue = "domibus.myQueue";
        String routingQueuePrefixProperty = "domibus.defaultQueue.routing.";


        List<String> routingQueuePrefixNameList = new ArrayList<>();
        routingQueuePrefixNameList.add("routing.rule1");
        when(domainContextExtService.getCurrentDomain()).thenReturn(domainDTO);
        when(domibusPropertyExtService.getNestedProperties(routingQueuePrefixProperty)).thenReturn(routingQueuePrefixNameList);
        when(jmsPluginQueueService.getRoutingQueueValue(routingQueuePrefixNameList, routingQueuePrefixProperty, queueContext, domainDTO)).thenReturn(routingQueueValue);

        String queueValue = jmsPluginQueueService.getQueueValue(queueContext, defaultQueueProperty, routingQueuePrefixProperty);
        Assertions.assertEquals(queueValue, routingQueueValue);
    }

    @Test
    public void getQueueValueWithDefaultQueue(@Mock QueueContext queueContext,
            @Mock DomainDTO domainDTO) throws MessageNotFoundException {
        String messageId = "123";
        String defaultQueueProperty = "domibus.defaultQueue";
        String defaultQueueValue = "domibus.myQueue";
        String routingQueuePrefixProperty = "domibus.defaultQueue.routing.";


        List<String> routingQueuePrefixNameList = new ArrayList<>();
        routingQueuePrefixNameList.add("routing.rule1");
        when(domainContextExtService.getCurrentDomain()).thenReturn(domainDTO);
        when(domibusPropertyExtService.getNestedProperties(routingQueuePrefixProperty)).thenReturn(routingQueuePrefixNameList);
        when(jmsPluginQueueService.getRoutingQueueValue(routingQueuePrefixNameList, routingQueuePrefixProperty, queueContext, domainDTO)).thenReturn(null);
        when(domibusPropertyExtService.getProperty(domainDTO, defaultQueueProperty)).thenReturn(defaultQueueValue);

        String queueValue = jmsPluginQueueService.getQueueValue(queueContext, defaultQueueProperty, routingQueuePrefixProperty);
        Assertions.assertEquals(queueValue, defaultQueueValue);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void getRoutingQueueValue(@Mock QueueContext queueContext,
            @Mock DomainDTO domainDTO) {
        List<String> routingQueuePrefixNameList = new ArrayList<>();
        String prefix = "routing.rule1";
        routingQueuePrefixNameList.add(prefix);
        String routingQueuePrefixProperty = "domibus.defaultQueue.routing.";
        String queueValue = "domibus.myQueue";
        when(jmsPluginQueueService.getRoutingQueue(routingQueuePrefixProperty, prefix, queueContext, domainDTO)).thenReturn(queueValue);

        String routingQueueValue = jmsPluginQueueService.getRoutingQueueValue(routingQueuePrefixNameList, routingQueuePrefixProperty, queueContext, domainDTO);
        Assertions.assertEquals(queueValue, routingQueueValue);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void getRoutingQueue(@Mock QueueContext queueContext,
            @Mock DomainDTO domainDTO) {


        String routingQueuePrefixProperty = "domibus.defaultQueue.routing.";
        String routingQueuePrefixName = "queue";

        String queueProperty = "domibus.queue.property";
        String queueValue = "domibus.myQueue";

        String serviceProperty = "serviceProperty";
        String serviceValue = "serviceValue";

        String actionProperty = "actionProperty";
        String actionValue = "actionValue";
        when(jmsPluginQueueService.getQueuePropertyName(routingQueuePrefixProperty, routingQueuePrefixName, "service")).thenReturn(serviceProperty);
        when(domibusPropertyExtService.getProperty(domainDTO, serviceProperty)).thenReturn(serviceValue);
        when(jmsPluginQueueService.getQueuePropertyName(routingQueuePrefixProperty, routingQueuePrefixName, "action")).thenReturn(actionProperty);
        when(domibusPropertyExtService.getProperty(domainDTO, actionProperty)).thenReturn(actionValue);
        when(jmsPluginQueueService.matchesQueueContext(serviceValue, actionValue, queueContext)).thenReturn(true);
        when(jmsPluginQueueService.getQueuePropertyName(routingQueuePrefixProperty, routingQueuePrefixName, "queue")).thenReturn(queueProperty);
        when(domibusPropertyExtService.getProperty(domainDTO, queueProperty)).thenReturn(queueValue);

        String routingQueue = jmsPluginQueueService.getRoutingQueue(routingQueuePrefixProperty, routingQueuePrefixName, queueContext, domainDTO);
        Assertions.assertEquals(routingQueue, queueValue);
    }

    @Test
    public void getQueuePropertyName() {
        String routingQueuePrefixProperty = "domibus.defaultQueue.routing";
        String routingQueuePrefixName = "rule1";

        String suffix = "queue";
        String queue = jmsPluginQueueService.getQueuePropertyName(routingQueuePrefixProperty, routingQueuePrefixName, suffix);
        Assertions.assertEquals(routingQueuePrefixProperty + "." + routingQueuePrefixName + "." + suffix, queue);
    }

    @Test
    public void matchesSubmissionWithServiceAndAction(@Mock QueueContext queueContext) {
        String service = "serviceValue";
        String action = "actionValue";
        when(queueContext.getService()).thenReturn(service);
        when(queueContext.getAction()).thenReturn(action);

        Assertions.assertTrue(jmsPluginQueueService.matchesQueueContext(service, action, queueContext));
    }

    @Test
    public void matchesSubmissionWithSameServiceAndDifferentAction(@Mock QueueContext queueContext) {
        String service = "serviceValue";
        String action = "actionValue";
        when(queueContext.getService()).thenReturn(service);
        when(queueContext.getAction()).thenReturn(action);

        Assertions.assertFalse(jmsPluginQueueService.matchesQueueContext(service, "myAction", queueContext));
    }

    @Test
    public void matchesSubmissionWithServiceAndNoAction(@Mock QueueContext queueContext) {
        String service = "serviceValue";
        when(queueContext.getService()).thenReturn(service);

        Assertions.assertTrue(jmsPluginQueueService.matchesQueueContext(service, null, queueContext));
        verify(queueContext, never()).getAction();
    }

    @Test
    public void matchesSubmissionWithDifferentServiceAndNoAction(@Mock QueueContext queueContext) {
        String service = "serviceValue";
        when(queueContext.getService()).thenReturn(service);

        Assertions.assertFalse(jmsPluginQueueService.matchesQueueContext("differentService", null, queueContext));
        verify(queueContext, never()).getAction();
    }

    @Test
    public void matchesSubmissionWithNoServiceAndAction(@Mock QueueContext queueContext) {
        String action = "actionValue";
        when(queueContext.getAction()).thenReturn(action);

        Assertions.assertTrue(jmsPluginQueueService.matchesQueueContext(null, action, queueContext));
        verify(queueContext, never()).getService();
    }

    @Test
    public void matchesSubmissionWithNoServiceAndDifferentAction(@Mock QueueContext queueContext) {
        String action = "actionValue";
        when(queueContext.getAction()).thenReturn(action);

        Assertions.assertFalse(jmsPluginQueueService.matchesQueueContext(null, "differentAction", queueContext));
        verify(queueContext, never()).getService();
    }

    @Test
    public void matchesSubmissionWithNoServiceAndNoAction(@Mock QueueContext queueContext) {
        Assertions.assertFalse(jmsPluginQueueService.matchesQueueContext(null, null, queueContext));
    }
}
