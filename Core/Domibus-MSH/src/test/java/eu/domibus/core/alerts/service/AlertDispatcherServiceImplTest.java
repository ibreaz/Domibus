package eu.domibus.core.alerts.service;

import eu.domibus.core.alerts.dao.AlertDao;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.service.Alert;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AlertDispatcherServiceImplTest {

    @InjectMocks
    private AlertDispatcherServiceImpl alertDispatcherService;

    @Mock
    private AlertService alertService;

    @Mock
    private AlertDao alertDao;

    @Mock
    protected AlertMethodFactory alertMethodFactory;

    @Test
    public void dispatch(@Mock final Alert alert, @Mock final AlertMethod alertMethod) {
        when(alertDao.read(alert.getEntityId())).thenReturn(new eu.domibus.core.alerts.model.persist.Alert());
        when(alertMethodFactory.getAlertMethod()).thenReturn(alertMethod);

        alertDispatcherService.dispatch(alert);

        InOrder inOrder = inOrder(alert, alertMethod, alertService);

        inOrder.verify(alert).setAlertStatus(AlertStatus.FAILED);
        inOrder.verify(alertMethod).sendAlert(alert);
        inOrder.verify(alert).setAlertStatus(AlertStatus.SUCCESS);
        inOrder.verify(alertService).handleAlertStatus(alert);
    }

    @Test
    void dispatchWithError(@Mock final Alert alert, @Mock final AlertMethod alertMethod) {
        when(alertDao.read(alert.getEntityId())).thenReturn(new eu.domibus.core.alerts.model.persist.Alert());
        when(alertMethodFactory.getAlertMethod()).thenReturn(alertMethod);
        doThrow(new RuntimeException("send failed")).when(alertMethod).sendAlert(alert);

        Assertions.assertThrows(RuntimeException.class, () -> alertDispatcherService.dispatch(alert));
        InOrder inOrder = inOrder(alert, alertService);
        inOrder.verify(alert).setAlertStatus(AlertStatus.FAILED);

        inOrder.verify(alert, never()).setAlertStatus(AlertStatus.SUCCESS);
        inOrder.verify(alertService).handleAlertStatus(alert);
    }

    @Test
    public void dispatchMissingAlert(@Mock final Alert alert) {
        when(alert.getAttempts()).thenReturn(0);
        when(alert.getMaxAttempts()).thenReturn(5);
        when(alertDao.read(anyLong())).thenReturn(null);
        alertDispatcherService.dispatch(alert);
        verify(alertService).enqueueAlert(alert);
        verify(alertService, never()).handleAlertStatus(alert);
    }

}
