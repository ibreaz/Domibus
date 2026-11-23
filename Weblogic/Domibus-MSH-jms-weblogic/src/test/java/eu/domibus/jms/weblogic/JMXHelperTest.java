package eu.domibus.jms.weblogic;

import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Test;

import javax.management.AttributeNotFoundException;
import javax.management.InstanceNotFoundException;
import javax.management.MBeanException;
import javax.management.ReflectionException;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;
import javax.naming.Context;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMX_PASSWORD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMX_URL;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMX_USER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JMXHelperTest {

    @Test
    void getJmxAuthDTO() throws ReflectionException, AttributeNotFoundException, InstanceNotFoundException, MBeanException {
        String adminUrl = "t3s://domibus-test-cluster-cls:1143";
        JMXAuthDTO jmxAuthDTO = new JMXHelper().getJmxAuthDTO(adminUrl);

        assertEquals(1143, jmxAuthDTO.getPort());
        assertEquals("domibus-test-cluster-cls", jmxAuthDTO.getHost());
        assertEquals("t3s", jmxAuthDTO.getProtocol());
    }

    @Test
    void onlyQueueCountConnectionsUseTheRequestTimeout() throws IOException {
        JMXHelper helper = spy(new JMXHelper());
        helper.domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        when(helper.domibusPropertyProvider.getProperty(DOMIBUS_JMX_URL)).thenReturn("t3s://admin.example:1143");
        when(helper.domibusPropertyProvider.getProperty(DOMIBUS_JMX_USER)).thenReturn("test-user");
        when(helper.domibusPropertyProvider.getProperty(DOMIBUS_JMX_PASSWORD)).thenReturn("test-password");

        JMXServiceURL url = new JMXServiceURL("t3s", "admin.example", 1143, JMXHelper.REMOTE_DOMAIN_RUNTIME_MBEANSERVER_JNDI);
        Map<String, Object> genericEnvironment = Map.of(
                Context.SECURITY_PRINCIPAL, "test-user",
                Context.SECURITY_CREDENTIALS, "test-password",
                JMXConnectorFactory.PROTOCOL_PROVIDER_PACKAGES, "weblogic.management.remote");
        Map<String, Object> queueCountEnvironment = new HashMap<>(genericEnvironment);
        queueCountEnvironment.put("jmx.remote.x.request.waiting.timeout", 25_000L);

        JMXConnector connector = mock(JMXConnector.class);
        doReturn(connector).when(helper).connect(any(JMXServiceURL.class), anyMap());

        assertSame(connector, helper.getQueueCountJMXConnector());
        assertSame(connector, helper.getJMXConnector());
        verify(helper).connect(url, queueCountEnvironment);
        verify(helper).connect(url, genericEnvironment);
    }
}
