package eu.domibus.jms.activemq;

import eu.domibus.jms.spi.helper.PriorityJmsTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.activemq.broker.jmx.BrokerViewMBean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
// ...existing code...
import org.springframework.jmx.access.MBeanProxyFactoryBean;
import org.springframework.jmx.support.MBeanServerConnectionFactoryBean;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Session;
import javax.management.MBeanServerConnection;

import static eu.domibus.jms.activemq.DomibusJMSActiveMQConfiguration.MQ_BROKER_NAME;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class DomibusJMSActiveMQConfigurationTest {

    @InjectMocks
    private DomibusJMSActiveMQConfiguration domibusJMSActiveMQConfiguration;

    @Mock
    private MBeanServerConnectionFactoryBean mBeanServerConnectionFactoryBean;

    @Mock
    private MBeanProxyFactoryBean mBeanProxyFactoryBean;

    @Mock
    private PriorityJmsTemplate jmsTemplate;

    @BeforeEach
    public void setUp() {
        // No-op, MockitoExtension handles mocks
    }

    @Test
    public void mBeanServerConnections() throws Exception {
        String serviceUrl = "service:jmx:rmi:///jndi/rmi://localhost:123/jmxrmi";
        String username = "someone";
        String password = "some password";
        MBeanServerConnection mBeanServerConnection = Mockito.mock(MBeanServerConnection.class);

        Mockito.when(mBeanServerConnectionFactoryBean.getObject()).thenReturn(mBeanServerConnection);

        MBeanServerConnection result = domibusJMSActiveMQConfiguration.mBeanServerConnections(serviceUrl, username, password);

        Mockito.verify(mBeanServerConnectionFactoryBean).setServiceUrl(serviceUrl);
        Mockito.verify(mBeanServerConnectionFactoryBean).setConnectOnStartup(false);
        Mockito.verify(mBeanServerConnectionFactoryBean).afterPropertiesSet();
        Assertions.assertEquals(mBeanServerConnection, result);
    }

    @Test
    public void mBeanProxyFactoryBean() throws Exception {
        final String brokerName = "localhost";
        final String serviceUrl = "service:jmx:rmi:///jndi/rmi://localhost:123/jmxrmi";
        final String username = "someone";
        final String password = "some password";
        BrokerViewMBean brokerViewMBean = Mockito.mock(BrokerViewMBean.class);

        Mockito.when(mBeanProxyFactoryBean.getObject()).thenReturn(brokerViewMBean);

        BrokerViewMBean result = domibusJMSActiveMQConfiguration.mBeanProxyFactoryBeans(brokerName, serviceUrl, username, password);

        Mockito.verify(mBeanProxyFactoryBean).setObjectName(MQ_BROKER_NAME + brokerName);
        Mockito.verify(mBeanProxyFactoryBean).setProxyInterface(BrokerViewMBean.class);
        Mockito.verify(mBeanProxyFactoryBean).setServiceUrl(serviceUrl);
        Mockito.verify(mBeanProxyFactoryBean).afterPropertiesSet();
        Assertions.assertEquals(brokerViewMBean, result);
    }

    @Test
    public void jmsSender() {
        ConnectionFactory connectionFactory = Mockito.mock(ConnectionFactory.class);
        Mockito.when(jmsTemplate.getConnectionFactory()).thenReturn(connectionFactory);

        domibusJMSActiveMQConfiguration.jmsSender(connectionFactory);

        Mockito.verify(jmsTemplate).setSessionTransacted(true);
        Mockito.verify(jmsTemplate).setSessionAcknowledgeMode(Session.SESSION_TRANSACTED);
        Mockito.verify(jmsTemplate).setConnectionFactory(connectionFactory);
    }
}
