package eu.domibus.core.alerts.configuration.common;

import eu.domibus.api.property.DomibusPropertyChangeNotifier;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.configuration.global.CommonConfigurationManager;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.exception.ConfigurationException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import java.util.List;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class AlertConfigurationServiceImplTest {

    @InjectMocks
    private AlertConfigurationServiceImpl alertConfigurationService;


    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private CommonConfigurationManager commonConfigurationManager;

    @Mock
    ApplicationContext applicationContext;

    @Mock
    DomibusPropertyChangeNotifier domibusPropertyChangeNotifier;

    @Test
    public void resetAll(@Mock AlertConfigurationManager alertConfigurationManager) {

        when(alertConfigurationService.getConfigurationManager(any(AlertType.class))).thenReturn(alertConfigurationManager);

        alertConfigurationService.resetAll();
        verify(commonConfigurationManager, times(AlertType.values().length)).reset();
    }

    @Test
    public void getMailSubject(@Mock AlertType alertType, @Mock AlertModuleConfiguration alertModuleConfiguration) {

        when(alertConfigurationService.getConfiguration(alertType)).thenReturn(alertModuleConfiguration);

        when(alertModuleConfiguration.getMailSubject()).thenReturn("email subject");

        String res = alertConfigurationService.getMailSubject(alertType);

        Assertions.assertTrue(res.equals("email subject"));
    }

    @Test
    public void getModuleConfiguration(@Mock AlertType alertType,
            @Mock AlertConfigurationManager alertConfigurationManager,
            @Mock AlertModuleConfiguration alertModuleConfiguration) {

        when(alertConfigurationService.getConfigurationManager(alertType)).thenReturn(alertConfigurationManager);

        when(alertConfigurationManager.getConfiguration()).thenReturn(alertModuleConfiguration);

        AlertModuleConfiguration res = alertConfigurationService.getConfiguration(alertType);

        Assertions.assertTrue(res == alertModuleConfiguration);
    }

}
