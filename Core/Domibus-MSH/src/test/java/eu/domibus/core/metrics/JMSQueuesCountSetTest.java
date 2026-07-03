package eu.domibus.core.metrics;

import com.codahale.metrics.Metric;
import eu.domibus.api.jms.JMSDestination;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedFunction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.*;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache *
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JMSQueuesCountSetTest {

    @Mock
    JMSManager jmsManager;

    @Mock
    AuthUtils authUtils;

    @Mock
    DomibusTaskExecutor domainTaskExecutor;

    @Test
    public void test_GetMetrics_FromDLQ() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = spy(new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, true, null, false));

        final Map<String, JMSDestination> jmsDestinationList = new TreeMap<>();
        final long nbMessages = 20;
        final String queueName = "domibus.DLQ";
        final JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(queueName);
        jmsDestination.setNumberOfMessages(nbMessages);
        jmsDestination.setType("Queue");
        jmsDestination.setInternal(true);
        jmsDestinationList.put(queueName, jmsDestination);
        doReturn(Collections.singletonList(jmsDestination)).when(jmsQueuesCountSet).getQueueNamesDLQ();

        //tested method
        final Map<String, Metric> metrics = jmsQueuesCountSet.getMetrics();

        Assertions.assertNotNull(metrics);
        Assertions.assertTrue(metrics.size() == 1);
        Assertions.assertTrue(metrics.containsKey(queueName));
    }

    @Test
    public void test_GetMetrics_FromQueues() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = spy(new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, false, null, false));

        final Map<String, JMSDestination> jmsDestinationList = new TreeMap<>();
        final long nbMessages = 20;
        final String queueName = "domibus.my.queue";
        final JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(queueName);
        jmsDestination.setNumberOfMessages(nbMessages);
        jmsDestination.setType("Queue");
        jmsDestination.setInternal(true);
        jmsDestinationList.put(queueName, jmsDestination);
        doReturn(Collections.singletonList(jmsDestination)).when(jmsQueuesCountSet).getQueuesAuthenticated();

        //tested method
        final Map<String, Metric> metrics = jmsQueuesCountSet.getMetrics();

        Assertions.assertNotNull(metrics);
        Assertions.assertTrue(metrics.size() == 1);
        Assertions.assertTrue(metrics.containsKey(queueName));
    }

    @Test
    public void test_getQueues() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, false, null, false);

        final SortedMap<String, JMSDestination> jmsDestinationList = new TreeMap<>();
        final long nbMessages = 20;
        final String queueName = "domibus.my.queue";
        final JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(queueName);
        jmsDestination.setNumberOfMessages(nbMessages);
        jmsDestination.setType("Queue");
        jmsDestination.setInternal(true);
        jmsDestinationList.put(queueName, jmsDestination);
        when(jmsManager.getDestinations()).thenReturn(jmsDestinationList);

        //tested method
        List<JMSDestination> result = jmsQueuesCountSet.getQueues();

        Assertions.assertNotNull(result);
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(queueName, result.get(0).getName());
    }

    @Test
    public void test_getQueuesAuthenticated() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, false, null, false);

        jmsQueuesCountSet.getQueuesAuthenticated();

        ArgumentCaptor<AuthenticatedFunction> functionCaptor = ArgumentCaptor.forClass(AuthenticatedFunction.class);
        ArgumentCaptor<String> usernameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<AuthRole> roleCaptor = ArgumentCaptor.forClass(AuthRole.class);
        verify(authUtils).runFunctionWithSecurityContext(functionCaptor.capture(), usernameCaptor.capture(), passwordCaptor.capture(), roleCaptor.capture());
        Assertions.assertNotNull(functionCaptor.getValue());
        Assertions.assertEquals("jms_metrics_user", usernameCaptor.getValue());
        Assertions.assertEquals("jms_metrics_password", passwordCaptor.getValue());
        Assertions.assertEquals(AuthRole.ROLE_AP_ADMIN, roleCaptor.getValue());
    }
}
