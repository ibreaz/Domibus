package eu.domibus.jms.activemq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.activemq.broker.jmx.BrokerViewMBean;
import org.apache.activemq.broker.jmx.QueueViewMBean;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;

import javax.management.MBeanServerConnection;
import javax.management.MBeanServerInvocationHandler;
import javax.management.ObjectName;
import java.util.HashMap;
import java.util.Map;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.0.1
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
public class DomibusJMSActiveMQBrokerTest {

    @InjectMocks
    private DomibusJMSActiveMQBroker domibusJMSActiveMQBroker = new DomibusJMSActiveMQBroker(
            "broker",
            "service:jmx:rmi:///jndi/rmi://localhost:123/jmxrmi",
            "someone",
            "some password",
            Mockito.mock(ObjectProvider.class),
            Mockito.mock(ObjectProvider.class)
    );

    @Mock
    private ObjectProvider<BrokerViewMBean> brokerViewMBeans;

    @Mock
    private ObjectProvider<MBeanServerConnection> mBeanServerConnections;

    @Mock
    private BrokerViewMBean brokerViewMBean;

    @Mock
    private MBeanServerConnection mBeanServerConnection;

    @BeforeEach
    public void setUp() throws Exception {
        // Inject mocks into private fields using reflection
        FieldUtils.writeField(domibusJMSActiveMQBroker, "brokerViewMBean", brokerViewMBean, true);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "mBeanServerConnection", mBeanServerConnection, true);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "queueMap", new HashMap<String, ObjectName>(), true);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "online", true, true);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "brokerViewMBeans", brokerViewMBeans, true);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "mBeanServerConnections", mBeanServerConnections, true);
    }

    @Test
    public void isMaster_returnsTrueWhenBrokerViewMBeanReturnsTheSlaveFlagAsFalse() {
        Mockito.when(brokerViewMBean.isSlave()).thenReturn(false);
        boolean master = domibusJMSActiveMQBroker.isMaster();
        Assertions.assertTrue(master, "Should have seen this broker as true when the broker view MBean doesn't see it as a slave");
    }

    @Test
    public void isMaster_returnsFalseWhenBrokerViewMBeanReturnsTheSlaveFlagAsTrue() {
        Mockito.when(brokerViewMBean.isSlave()).thenReturn(true);
        boolean master = domibusJMSActiveMQBroker.isMaster();
        Assertions.assertFalse(master, "Should have seen this broker as false when the broker view MBean sees it as a slave");
    }

    @Test
    public void getQueueViewMBean_retrieveByQueueName() throws Exception {
        final String queueName = "queueName";
        ObjectName objectName = Mockito.mock(ObjectName.class);
        QueueViewMBean queueViewMBean = Mockito.mock(QueueViewMBean.class);
        Map<String, ObjectName> queueMap = new HashMap<>();
        queueMap.put(queueName, objectName);
        FieldUtils.writeField(domibusJMSActiveMQBroker, "queueMap", queueMap, true);
        DomibusJMSActiveMQBroker spyBroker = Mockito.spy(domibusJMSActiveMQBroker);
        Mockito.doReturn(queueViewMBean).when(spyBroker).getQueueViewMBean(objectName);
        Mockito.doReturn(queueMap).when(spyBroker).getQueueMap();
        QueueViewMBean result = spyBroker.getQueueViewMBean(queueName);
        Assertions.assertSame(queueViewMBean, result, "Should have returned the correct MBean from the queue map when retrieving it by its queue name");
    }

    @Test
    public void getQueueViewMBean_retrieveByObjectName() {
        ObjectName objectName = Mockito.mock(ObjectName.class);
        QueueViewMBean queueViewMBean = Mockito.mock(QueueViewMBean.class);
        Mockito.mockStatic(MBeanServerInvocationHandler.class)
                .when(() -> MBeanServerInvocationHandler.newProxyInstance(mBeanServerConnection, objectName, QueueViewMBean.class, true))
                .thenReturn(queueViewMBean);
        QueueViewMBean result = domibusJMSActiveMQBroker.getQueueViewMBean(objectName);
        Assertions.assertSame(queueViewMBean, result, "Should have returned the correct MBean from the queue map when retrieving it by its object name");
    }

    @Test
    public void getQueueMap_returnsExistingQueueMapWhenAlreadyPopulated() throws Exception {
        ObjectName objectName = Mockito.mock(ObjectName.class);
        Map<String, ObjectName> queueMap = getQueueMap();
        queueMap.put("queueName", objectName);
        domibusJMSActiveMQBroker.getQueueMap();
        Mockito.verify(brokerViewMBean, Mockito.never()).getQueues();
    }

    @Test
    public void getQueueMap_lazyInitializesQueueMap() throws Exception {
        ObjectName objectName = Mockito.mock(ObjectName.class);
        QueueViewMBean queueViewMBean = Mockito.mock(QueueViewMBean.class);
        String queueName = "queueName";
        Map<String, ObjectName> queueMap = getQueueMap();
        Assertions.assertTrue(queueMap.isEmpty(), "Should have had the queue map not already populated");
        DomibusJMSActiveMQBroker spyBroker = Mockito.spy(domibusJMSActiveMQBroker);
        Mockito.doReturn(queueViewMBean).when(spyBroker).getQueueViewMBean(objectName);
        Mockito.when(brokerViewMBean.getQueues()).thenReturn(new ObjectName[]{objectName});
        Mockito.when(queueViewMBean.getName()).thenReturn(queueName);
        Map<String, ObjectName> result = spyBroker.getQueueMap();
        Assertions.assertSame(queueMap, result, "Should have returned the same queue map");
        Assertions.assertSame(objectName, result.get(queueName), "Should have populated the queue map");
    }

    @Test
    public void refresh() throws Exception {
        ObjectName objectName = Mockito.mock(ObjectName.class);
        Map<String, ObjectName> queueMap = getQueueMap();
        queueMap.put("queueViewMBeanName", objectName);
        Mockito.when(mBeanServerConnections.getObject(Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(mBeanServerConnection);
        Mockito.when(brokerViewMBeans.getObject(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(brokerViewMBean);
        domibusJMSActiveMQBroker.refresh();
        Assertions.assertSame(brokerViewMBean, getBrokerViewMBean(), "Should have refreshed the broker view MBean");
        Assertions.assertSame(mBeanServerConnection, getMBeanServerConnection(), "Should have refreshed the server connection MBean");
        Assertions.assertTrue(queueMap.isEmpty(), "Should have had the queue map cleared");
    }

    private Map<String, ObjectName> getQueueMap() throws IllegalAccessException {
        return (Map<String, ObjectName>) FieldUtils.readField(domibusJMSActiveMQBroker, "queueMap", true);
    }

    private BrokerViewMBean getBrokerViewMBean() throws IllegalAccessException {
        return (BrokerViewMBean) FieldUtils.readField(domibusJMSActiveMQBroker, "brokerViewMBean", true);
    }

    private MBeanServerConnection getMBeanServerConnection() throws IllegalAccessException {
        return (MBeanServerConnection) FieldUtils.readField(domibusJMSActiveMQBroker, "mBeanServerConnection", true);
    }

}
