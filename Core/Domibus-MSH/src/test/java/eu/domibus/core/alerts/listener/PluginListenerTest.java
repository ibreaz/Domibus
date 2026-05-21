package eu.domibus.core.alerts.listener;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.service.AlertService;
import eu.domibus.core.alerts.service.EventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginListenerTest {

    @InjectMocks
    private PluginEvenListener pluginListener;

    @Mock
    private EventService eventService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private AlertService alertService;

    @Mock
    private DatabaseUtil databaseUtil;

    @Test
    public void onPluginEvent_noDomain(@Mock final Event event, @Mock final Alert alert) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("userName");

        pluginListener.onPluginEvent(event, null);
        verify(domainContextProvider).clearCurrentDomain();
        verify(eventService).persistEvent(event);
        verify(alertService).createAndEnqueueAlertOnPluginEvent(event);
    }

    @Test
    public void onPluginEvent(@Mock final Event event, @Mock final Alert alert) {
        final String domain = "domain";
        when(databaseUtil.getDatabaseUserName()).thenReturn("userName");

        pluginListener.onPluginEvent(event, domain);
        verify(domainContextProvider).setCurrentDomain(domain);
        verify(eventService).persistEvent(event);
        verify(alertService).createAndEnqueueAlertOnPluginEvent(event);
    }
}
