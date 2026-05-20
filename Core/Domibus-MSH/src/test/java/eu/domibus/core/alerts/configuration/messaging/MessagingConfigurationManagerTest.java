package eu.domibus.core.alerts.configuration.messaging;

import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.ConfigurationReader;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.service.ConfigurationLoader;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessagingConfigurationManagerTest {

    @InjectMocks
    MessagingConfigurationManager configurationManager;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private ConfigurationLoader<MessagingModuleConfiguration> loader;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Test
    public void getAlertType() {
        AlertType res = configurationManager.getAlertType();
        assertEquals(res, AlertType.MSG_STATUS_CHANGED);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getConfiguration(@Mock MessagingModuleConfiguration configuration) {
        when(loader.getConfiguration(any(ConfigurationReader.class))).thenReturn(configuration);
        MessagingModuleConfiguration res = configurationManager.getConfiguration();
        assertEquals(res, configuration);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void reset() {
        configurationManager.reset();
        verify(loader).resetConfiguration();
    }

    @Test
    public void readConfigurationEachMessagetStatusItsOwnAlertLevel() {
        final String mailSubject = "Messsage status changed";
        final List<String> messageCommunicationStates = new ArrayList<>(Arrays.asList("SEND_FAILURE", "SEND_FAILURE", "SEND_ENQUEUED", "ACKNOWLEDGED"));
        ;
        final List<String> messageCommunicationLevels = new ArrayList<>(Arrays.asList("HIGH", "HIGH", "MEDIUM", "LOW"));
        when(configurationManager.isAlertModuleEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_STATES)).thenReturn(messageCommunicationStates);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_LEVEL)).thenReturn(messageCommunicationLevels);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_MAIL_SUBJECT)).thenReturn(mailSubject);

        final MessagingModuleConfiguration messagingConfiguration = configurationManager.readConfiguration();
        assertEquals(mailSubject, messagingConfiguration.getMailSubject());
        assertEquals(AlertLevel.HIGH, messagingConfiguration.getAlertLevel(MessageStatus.SEND_FAILURE));
        assertEquals(AlertLevel.LOW, messagingConfiguration.getAlertLevel(MessageStatus.ACKNOWLEDGED));
        assertEquals(3, messagingConfiguration.messageStatusLevels.size());
        assertTrue(messagingConfiguration.isActive());
        messagingConfiguration.addStatusLevelAssociation(MessageStatus.SEND_FAILURE, AlertLevel.HIGH);
        messagingConfiguration.addStatusLevelAssociation(MessageStatus.SEND_ENQUEUED, AlertLevel.MEDIUM);
        messagingConfiguration.addStatusLevelAssociation(MessageStatus.ACKNOWLEDGED, AlertLevel.LOW);
    }

    @Test
    public void readConfigurationEachMessagetStatusHasTheSameAlertLevel() {
        final String mailSubject = "Messsage status changed";
        when(configurationManager.isAlertModuleEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_STATES)).thenReturn(new ArrayList<>(Arrays.asList("SEND_FAILURE", "ACKNOWLEDGED")));
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_LEVEL)).thenReturn(new ArrayList<>(Arrays.asList("HIGH")));
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_MAIL_SUBJECT)).thenReturn(mailSubject);

        final MessagingModuleConfiguration messagingConfiguration = configurationManager.readConfiguration();

        assertEquals(mailSubject, messagingConfiguration.getMailSubject());
        assertEquals(AlertLevel.HIGH, messagingConfiguration.getAlertLevel(MessageStatus.SEND_FAILURE));
        assertEquals(AlertLevel.HIGH, messagingConfiguration.getAlertLevel(MessageStatus.ACKNOWLEDGED));
        assertTrue(messagingConfiguration.isActive());
    }

    @Test
    public void readConfigurationIncorrectProperty() {
        when(configurationManager.isAlertModuleEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_STATES)).thenReturn(new ArrayList<>(Arrays.asList("SEND_FLOP")));
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_LEVEL)).thenReturn(new ArrayList<>(Arrays.asList("HIGH")));
        final MessagingModuleConfiguration messagingConfiguration = configurationManager.readConfiguration();
        assertFalse(messagingConfiguration.isActive());
    }

    @Test
    public void readMessageConfigurationActiveFalse() {
        final String mailSubject = "Messsage status changed";
        when(configurationManager.isAlertModuleEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_MAIL_SUBJECT)).thenReturn(mailSubject);
        final MessagingModuleConfiguration messagingConfiguration = configurationManager.readConfiguration();
        assertEquals(messagingConfiguration.getMailSubject(), mailSubject);
    }

    @Test
    public void readMessageConfigurationEmptyStatus() {
        when(configurationManager.isAlertModuleEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_STATES)).thenReturn(new ArrayList<>());
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_LEVEL)).thenReturn(new ArrayList<>());
        final MessagingModuleConfiguration messagingConfiguration = configurationManager.readConfiguration();
        assertFalse(messagingConfiguration.isActive());
    }

}
