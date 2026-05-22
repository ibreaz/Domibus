package eu.domibus.core.alerts.listener;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.listener.generic.DefaultEventListener;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.service.AlertService;
import eu.domibus.core.alerts.service.EventService;
import org.junit.jupiter.api.Disabled;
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
public class DefaultEventListenerTest {

    @Mock
    private EventService eventService;

    @Mock
    private AlertService alertService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DatabaseUtil databaseUtil;

    @InjectMocks
    private DefaultEventListener userAccountListener;

    @Test
    public void onLoginFailure(@Mock final Event event) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("databaseUserName");

        userAccountListener.onEvent(event, null);
        verify(domainContextProvider).clearCurrentDomain();
        verify(eventService).persistEvent(event);
        verify(alertService).createAndEnqueueAlertOnEvent(event);
        verify(databaseUtil).getDatabaseUserName();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void onLoginFailure_domain(@Mock final Event event) {
        String domain = "domain";
        when(databaseUtil.getDatabaseUserName()).thenReturn("databaseUserName");

        userAccountListener.onEvent(event, domain);
//        verify(domainContextProvider).setCurrentDomain(any());
        verify(eventService).persistEvent(event);
        verify(alertService).createAndEnqueueAlertOnEvent(event);
        verify(databaseUtil).getDatabaseUserName();
    }
}
