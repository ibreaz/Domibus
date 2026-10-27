package eu.domibus.core.alerts.listener;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.dao.EventDao;
import eu.domibus.core.alerts.listener.generic.RepetitiveEventListener;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.service.AlertService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RepetitiveEventsListenerTest {

    @InjectMocks
    private RepetitiveEventListener passwordEventsListener;

    @Mock
    private AlertService alertService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private EventDao eventDao;

    @Mock
    private DatabaseUtil databaseUtil;

    @Test
    public void testPasswordEvent() throws Exception {
        setExpectations();
        passwordEventsListener.onEvent(new Event(), "default");
        setVerifications();
    }

    void setExpectations() {
        when(eventDao.read(anyLong())).thenReturn(new eu.domibus.core.alerts.model.persist.Event());
    }

    void setVerifications() {
        InOrder inOrder = inOrder(alertService);
        inOrder.verify(alertService).createAndEnqueueAlertOnEvent(any(Event.class));
    }
}
