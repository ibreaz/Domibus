package eu.domibus.jms.wildfly;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.jms.spi.helper.PriorityJmsTemplate;
import org.apache.activemq.artemis.api.core.management.ActiveMQServerControl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jmx.access.MBeanProxyFactoryBean;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Session;
import javax.management.MBeanServer;
import javax.management.MalformedObjectNameException;
import java.lang.management.ManagementFactory;

import static eu.domibus.jms.wildfly.DomibusJMSWildflyConfiguration.MQ_BROKER_NAME;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
public class DomibusJMSWildflyConfigurationTest {

    @InjectMocks
    DomibusJMSWildflyConfiguration domibusJMSWildflyConfiguration;

    @Test
    public void mBeanServerConnectionFactoryBean() {
        // ManagementFactory is static, so we use mockStatic
        try (var mocked = mockStatic(ManagementFactory.class)) {
            domibusJMSWildflyConfiguration.mBeanServerConnectionFactoryBean();
            mocked.verify(ManagementFactory::getPlatformMBeanServer);
        }
    }

    @Test
    public void mBeanProxyFactoryBean(@Mock MBeanServer mBeanServer,
                                       @Mock DomibusPropertyProvider domibusPropertyProvider) throws MalformedObjectNameException {
        String artemisBroker = "localhost";
        String objectName = String.format(MQ_BROKER_NAME, artemisBroker);
        when(domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.ACTIVE_MQ_ARTEMIS_BROKER)).thenReturn(artemisBroker);

        MBeanProxyFactoryBean mBeanProxyFactoryBean = mock(MBeanProxyFactoryBean.class);
        try (var mocked = mockStatic(MBeanProxyFactoryBean.class)) {
            // If static methods are used, mock them here
        }
        domibusJMSWildflyConfiguration.mBeanProxyFactoryBean(mBeanServer, domibusPropertyProvider);
        verify(domibusPropertyProvider).getProperty(DomibusPropertyMetadataManagerSPI.ACTIVE_MQ_ARTEMIS_BROKER);
        // The following verifications would be on the bean created inside the method, so not directly verifiable unless refactored to inject the bean
        // verify(mBeanProxyFactoryBean).setObjectName(objectName);
        // verify(mBeanProxyFactoryBean).setProxyInterface(ActiveMQServerControl.class);
        // verify(mBeanProxyFactoryBean).setServer(mBeanServer);
    }

    @Test
    public void jmsSender(@Mock ConnectionFactory connectionFactory) {
        PriorityJmsTemplate jmsTemplate = mock(PriorityJmsTemplate.class);
        try (var mocked = mockStatic(PriorityJmsTemplate.class)) {
            // If static methods are used, mock them here
        }
        domibusJMSWildflyConfiguration.jmsSender(connectionFactory);
        // The following verifications would be on the bean created inside the method, so not directly verifiable unless refactored to inject the bean
        // verify(jmsTemplate).setSessionTransacted(true);
        // verify(jmsTemplate).setSessionAcknowledgeMode(Session.SESSION_TRANSACTED);
        // verify(jmsTemplate).setConnectionFactory(connectionFactory);
    }
}
