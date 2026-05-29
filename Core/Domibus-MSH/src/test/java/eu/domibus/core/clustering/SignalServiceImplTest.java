package eu.domibus.core.clustering;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JMSMessageBuilder;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.messaging.MessageConstants;
import org.mockito.ArgumentCaptor;
import jakarta.jms.Topic;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DEPLOYMENT_CLUSTERED;
import static org.mockito.Mockito.verify;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class SignalServiceImplTest {

    @Mock
    protected JMSManager jmsManager;

    @Mock
    protected Topic clusterCommandTopic;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    SignalServiceImpl signalService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSignalTrustStoreUpdate_NoException_MessageSent() {
        Domain domain = Mockito.mock(Domain.class);
        Mockito.when(domain.getCode()).thenReturn("domainCode");

        signalService.signalTrustStoreUpdate(domain);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.RELOAD_TRUSTSTORE, commandPropertiesActual.get(Command.COMMAND));
        Assertions.assertEquals("domainCode", commandPropertiesActual.get(MessageConstants.DOMAIN));
    }

    @Test
    public void testSignalPModeUpdate_NoException_MessageSent() {
        Domain domain = Mockito.mock(Domain.class);
        Mockito.when(domain.getCode()).thenReturn("domainCode");
        Mockito.when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        signalService.signalPModeUpdate();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.RELOAD_PMODE, commandPropertiesActual.get(Command.COMMAND));
        Assertions.assertEquals("domainCode", commandPropertiesActual.get(MessageConstants.DOMAIN));
    }


    @Test
    public void testSignalLoggingSetLevel_NoException_MessageSent() {
        final String name = "eu.domibus";
        final String level = "INFO";

        signalService.signalLoggingSetLevel(name, level);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.LOGGING_SET_LEVEL, commandPropertiesActual.get(Command.COMMAND));
        Assertions.assertEquals(level, commandPropertiesActual.get(CommandProperty.LOG_LEVEL));
        Assertions.assertEquals(name, commandPropertiesActual.get(CommandProperty.LOG_NAME));
    }

    @Test
    public void testSignalResetLogging_NoException_MessageSent() {
        signalService.signalLoggingReset();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.LOGGING_RESET, commandPropertiesActual.get(Command.COMMAND));
    }


    @Test
    public void testSendMessage_NoException_MessageSent() {
        Map<String, String> commandProperties = new HashMap<>();
        commandProperties.put("key", "value");

        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED)).thenReturn(true);

        JmsMessage jmsMessage = Mockito.mock(JmsMessage.class);
        JMSMessageBuilder jmsMessageBuilder = Mockito.mock(JMSMessageBuilder.class);

        try (MockedStatic<JMSMessageBuilder> mockedStatic = Mockito.mockStatic(JMSMessageBuilder.class)) {
            mockedStatic.when(JMSMessageBuilder::create).thenReturn(jmsMessageBuilder);
            Mockito.when(jmsMessageBuilder.properties(commandProperties)).thenReturn(jmsMessageBuilder);
            Mockito.when(jmsMessageBuilder.build()).thenReturn(jmsMessage);

            signalService.sendMessage(commandProperties);

            Mockito.verify(jmsManager).sendMessageToTopic(jmsMessage, clusterCommandTopic, true);
        }
    }

    @Test
    public void signalMessageFiltersUpdated() {
        Domain domain = Mockito.mock(Domain.class);
        Mockito.when(domain.getCode()).thenReturn("default");
        Mockito.when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        signalService.signalMessageFiltersUpdated();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.MESSAGE_FILTER_UPDATE, commandPropertiesActual.get(Command.COMMAND));
    }

    @Test
    public void signalClearCaches() {
        Domain domain = new Domain("default", "default");
        Mockito.when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);

        signalService.signalClearCaches();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(signalService).sendMessage(captor.capture());
        Map<String, String> commandPropertiesActual = captor.getValue();
        Assertions.assertNotNull(commandPropertiesActual);
        Assertions.assertEquals(Command.EVICT_CACHES, commandPropertiesActual.get(Command.COMMAND));
    }
}
