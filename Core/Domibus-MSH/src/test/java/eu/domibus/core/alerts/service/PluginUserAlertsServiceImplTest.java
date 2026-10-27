package eu.domibus.core.alerts.service;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.user.UserEntityBase;
import eu.domibus.core.alerts.configuration.account.AccountDisabledModuleConfiguration;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.user.plugin.AuthenticationDAO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginUserAlertsServiceImplTest {

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthenticationDAO userDao;

    @Mock
    private EventService eventService;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @InjectMocks
    private PluginUserAlertsServiceImpl userAlertsService;

    @Test
    public void testGetMaximumDefaultPasswordAgeProperty() {
        String prop = userAlertsService.getMaximumDefaultPasswordAgeProperty();

        Assertions.assertEquals(PluginUserAlertsServiceImpl.MAXIMUM_DEFAULT_PASSWORD_AGE, prop);
    }

    @Test
    public void testGetMaximumPasswordAgeProperty() {
        String prop = userAlertsService.getMaximumPasswordAgeProperty();

        Assertions.assertEquals(PluginUserAlertsServiceImpl.MAXIMUM_PASSWORD_AGE, prop);
    }

    @Test
    public void testGetEventTypeForPasswordExpired() {
        EventType val = userAlertsService.getEventTypeForPasswordExpired();

        Assertions.assertEquals(EventType.PLUGIN_PASSWORD_EXPIRED, val);
    }

    @Test
    public void testGetUserType() {
        UserEntityBase.Type val = userAlertsService.getUserType();

        Assertions.assertEquals(UserEntityBase.Type.PLUGIN, val);
    }

    @Test
    public void testGetAccountDisabledConfiguration(@Mock AccountDisabledModuleConfiguration accountDisabledModuleConfiguration) {

        when(alertConfigurationService.getConfiguration(AlertType.PLUGIN_USER_ACCOUNT_DISABLED)).thenReturn(accountDisabledModuleConfiguration);
        InOrder inOrder = inOrder(alertConfigurationService);
        userAlertsService.getAccountDisabledConfiguration();
        inOrder.verify(alertConfigurationService).getConfiguration(AlertType.PLUGIN_USER_ACCOUNT_DISABLED);
    }
}
