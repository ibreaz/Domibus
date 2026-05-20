package eu.domibus.core.metrics;

import com.codahale.metrics.Metric;
import eu.domibus.api.jms.JMSDestination;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedFunction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
    @Disabled("EDELIVERY-16641")
    public void test_GetMetrics_FromDLQ() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, true, null, false);

        final Map<String, JMSDestination> jmsDestinationList = new TreeMap<>();
        final long nbMessages = 20;
        final String queueName = "domibus.DLQ";
        final JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(queueName);
        jmsDestination.setNumberOfMessages(nbMessages);
        jmsDestination.setType("Queue");
        jmsDestination.setInternal(true);
        jmsDestinationList.put(queueName, jmsDestination);
        when(jmsQueuesCountSet.getQueueNamesDLQ()).thenReturn(Collections.singletonList(jmsDestination));

        //tested method
        final Map<String, Metric> metrics = jmsQueuesCountSet.getMetrics();

        Assertions.assertNotNull(metrics);
        Assertions.assertTrue(metrics.size() == 1);
        Assertions.assertTrue(metrics.containsKey(queueName));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_GetMetrics_FromQueues() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, false, null, false);

        final Map<String, JMSDestination> jmsDestinationList = new TreeMap<>();
        final long nbMessages = 20;
        final String queueName = "domibus.my.queue";
        final JMSDestination jmsDestination = new JMSDestination();
        jmsDestination.setName(queueName);
        jmsDestination.setNumberOfMessages(nbMessages);
        jmsDestination.setType("Queue");
        jmsDestination.setInternal(true);
        jmsDestinationList.put(queueName, jmsDestination);
        when(jmsQueuesCountSet.getQueuesAuthenticated()).thenReturn(Collections.singletonList(jmsDestination));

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
    @Disabled("EDELIVERY-16641")
    public void test_getQueuesAuthenticated() {
        //tested class
        JMSQueuesCountSet jmsQueuesCountSet = new JMSQueuesCountSet(jmsManager, authUtils, domainTaskExecutor, 20, false, null, false);

        jmsQueuesCountSet.getQueuesAuthenticated();
        AuthenticatedFunction function;
        String username;
        String password;
        AuthRole role;

        verify(authUtils).runFunctionWithSecurityContext(function = any(),
                username = any(), password = any(), role = any());
        Assertions.assertNotNull(function);
        Assertions.assertEquals("jms_metrics_user", username);
        Assertions.assertEquals("jms_metrics_password", password);
        Assertions.assertEquals(AuthRole.ROLE_AP_ADMIN, role);
        verify(authUtils).runFunctionWithSecurityContext(any(AuthenticatedFunction.class), anyString(), anyString(), any(AuthRole.class));
    }
}
