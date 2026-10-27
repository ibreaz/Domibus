package eu.domibus.core.alerts.configuration;

import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.configuration.account.AccountDisabledModuleConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.configuration.generic.DefaultConfigurationManager;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.ConfigurationLoader;
import eu.domibus.core.alerts.model.service.ConfigurationLoaderTest;
import eu.domibus.core.alerts.model.service.Event;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DefaultAlertConfigurationManagerTest {

    @InjectMocks
    DefaultConfigurationManager configurationReader = new DefaultConfigurationManager(AlertType.ARCHIVING_NOTIFICATION_FAILED);

    @Mock
    ConfigurationLoader<AccountDisabledModuleConfiguration> loader;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Test
    public void readLoginFailureConfigurationMainModuleInactive() {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(false);

        final AlertModuleConfiguration loginFailureConfiguration = configurationReader.readConfiguration();

        assertFalse(loginFailureConfiguration.isActive());
    }

    @Test
    public void readLoginFailureConfigurationModuleInactive() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(true);
        final AlertModuleConfiguration loginFailureConfiguration = configurationReader.readConfiguration();
        assertFalse(loginFailureConfiguration.isActive());
    }

    @Test
    public void readLoginFailureConfiguration() {
        final String mailSubject = "mailSubject";
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_LEVEL)).thenReturn("MEDIUM");
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_MAIL_SUBJECT)).thenReturn(mailSubject);
        final AlertModuleConfiguration configuration = configurationReader.readConfiguration();
        assertTrue(configuration.isActive());
        Event event = new Event(EventType.ARCHIVING_NOTIFICATION_FAILED);
        assertEquals(AlertLevel.MEDIUM, configuration.getAlertLevel(event));
        assertEquals(mailSubject, configuration.getMailSubject());
    }

    @Test
    public void readLoginFailureConfigurationWrongAlertLevelConfig() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_LEVEL)).thenReturn("WHAT?");
        final AlertModuleConfiguration loginFailureConfiguration = configurationReader.readConfiguration();
        assertFalse(loginFailureConfiguration.isActive());
    }
}
