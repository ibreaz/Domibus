package eu.domibus.tomcat.server;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.management.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DEPLOYMENT_CLUSTERED;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ServerInfoServiceImplTest {

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    @Spy
    ServerInfoServiceImpl serverInfoService;

    @Test
    public void getServerPortWhenJmxCallSucceeds() throws ReflectionException, MalformedObjectNameException, AttributeNotFoundException, InstanceNotFoundException, MBeanException {
        Mockito.when(serverInfoService.getPortUsingJmx()).thenReturn(8090);
        Assertions.assertEquals(8090, serverInfoService.getServerPort());
    }

    @Test
    public void getServerPortWhenJmxPortCannotBeFoundCallFails() throws ReflectionException, MalformedObjectNameException, AttributeNotFoundException, InstanceNotFoundException, MBeanException {
        Mockito.when(serverInfoService.getPortUsingJmx()).thenReturn(null);
        Assertions.assertEquals(8080, serverInfoService.getServerPort());
    }

    @Test
    public void validateDomibusNodeIdFailsWhenClusteredAndNodeIdIsEmpty() {
        // given
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED)).thenReturn(true);
        Mockito.doReturn("").when(serverInfoService).getDomibusNodeId();

        // when
        DomibusCoreException exception = Assertions.assertThrows(DomibusCoreException.class, () -> serverInfoService.validateDomibusNodeId());

        // then
        Assertions.assertTrue(exception.getMessage().contains("domibus.node.id"));
    }

    @Test
    public void validateDomibusNodeIdFailsWhenClusteredAndNodeIdIsMissing() {
        // given
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED)).thenReturn(true);
        Mockito.doReturn(null).when(serverInfoService).getDomibusNodeId();

        // when
        DomibusCoreException exception = Assertions.assertThrows(DomibusCoreException.class, () -> serverInfoService.validateDomibusNodeId());

        // then
        Assertions.assertTrue(exception.getMessage().contains("domibus.node.id"));
    }

    @Test
    public void validateDomibusNodeIdPassesWhenClusteredAndNodeIdIsSet() {
        // given
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED)).thenReturn(true);
        Mockito.doReturn("01").when(serverInfoService).getDomibusNodeId();

        // when
        serverInfoService.validateDomibusNodeId();

        // then
        Mockito.verify(serverInfoService).getDomibusNodeId();
    }

    @Test
    public void validateDomibusNodeIdPassesWhenNotClusteredAndNodeIdIsMissing() {
        // given
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED)).thenReturn(false);

        // when
        serverInfoService.validateDomibusNodeId();

        // then
        Mockito.verify(serverInfoService, Mockito.never()).getDomibusNodeId();
    }
}
