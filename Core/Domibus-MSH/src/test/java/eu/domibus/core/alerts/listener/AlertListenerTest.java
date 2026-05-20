package eu.domibus.core.alerts.listener;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.service.AlertDispatcherService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AlertListenerTest {

    @Mock
    private AlertDispatcherService alertDispatcherService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DatabaseUtil databaseUtil;

    @InjectMocks
    private AlertListener alertListener;

    @Test
    public void onAlertWithDomain(@Mock final Alert alert) {
        final String domain = "domain";
        alertListener.onAlert(alert, domain);
        verify(domainContextProvider).setCurrentDomain(domain);
        verify(alertDispatcherService).dispatch(alert);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void onAlertWithSuper(@Mock final Alert alert) {
        final String domain = null;
        alertListener.onAlert(alert, domain);
//        verify(domainContextProvider, never()).setCurrentDomain(any());
        verify(alertDispatcherService).dispatch(alert);
    }
}
