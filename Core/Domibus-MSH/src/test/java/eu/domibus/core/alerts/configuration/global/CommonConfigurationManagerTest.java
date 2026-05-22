package eu.domibus.core.alerts.configuration.global;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.validators.DomibusPropertyValidator;
import eu.domibus.core.alerts.model.service.ConfigurationLoader;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.ConfigurationReader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CommonConfigurationManagerTest {

    @InjectMocks
    CommonConfigurationManager configurationManager;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private ConfigurationLoader<CommonConfiguration> loader;

    @Mock
    private AlertConfigurationService configurationService;

    @Test
    public void getConfiguration(@Mock CommonConfiguration configuration) {
        when(loader.getConfiguration(any(ConfigurationReader.class))).thenReturn(configuration);
        CommonConfiguration res = configurationManager.getConfiguration();
        assertEquals(res, configuration);
    }

    @Test
    public void reset() {
        configurationManager.reset();
        verify(loader).resetConfiguration();
    }

    @Test
    public void readConfiguration() {
        final String sender = "thomas.dussart@ec.eur.europa.com";
        final String receiver = "f.f@f.com";
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_ALERT_MAIL_SENDING_ACTIVE)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SENDER_EMAIL)).thenReturn(sender);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_RECEIVER_EMAIL)).thenReturn(receiver);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ALERT_CLEANER_ALERT_LIFETIME)).thenReturn(20);

        final CommonConfiguration commonConfiguration = configurationManager.readConfiguration();

        assertEquals(sender, commonConfiguration.getSendFrom());
        assertEquals(receiver, commonConfiguration.getSendTo());
        assertEquals(20, commonConfiguration.getAlertLifeTimeInDays(), 0);
    }

    @Test
    public void readDomainEmptyEmailConfiguration() {

        final String sender = "";
        final String receiver = "abc@gmail.com";
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SENDER_EMAIL)).thenReturn(sender);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_RECEIVER_EMAIL)).thenReturn(receiver);
        try {
            configurationManager.readDomainEmailConfiguration(1, 2);
            Assertions.fail();
        } catch (IllegalArgumentException ex) {
            Assertions.assertEquals(ex.getMessage(), "Empty sender/receiver email address configured for the alert module.");
        }
    }

    @Test
    public void readDomainInvalidEmailConfiguration() {

        final String sender = "abc.def@mail#g.c";
        final String receiver = "abcd@gmail.com";
        List<String> emailsToValidate = new ArrayList<>();
        emailsToValidate.add(sender);
        emailsToValidate.add(receiver);
        DomibusPropertyValidator validator = DomibusPropertyMetadata.Type.EMAIL.getValidator();
        validator.isValid(sender);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_SENDER_EMAIL)).thenReturn(sender);
        when(domibusPropertyProvider.getProperty(DOMIBUS_ALERT_RECEIVER_EMAIL)).thenReturn("receiver", "false");
        try {
            configurationManager.readDomainEmailConfiguration(1, 2);
            Assertions.fail();
        } catch (IllegalArgumentException ex) {
            Assertions.assertEquals(ex.getMessage(), "Invalid sender/receiver email address configured for the alert module: abc.def@mail#g.c");
        }
    }
}
