package eu.domibus.ext.delegate.services.monitoring;

import eu.domibus.api.monitoring.DomibusMonitoringService;
import eu.domibus.api.util.AOPUtil;
import eu.domibus.ext.domain.monitoring.MonitoringInfoDTO;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.DomibusMonitoringExtException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusMonitoringEbms3ServiceInterceptorTest {

    @InjectMocks
    DomibusMonitoringServiceInterceptor domibusMonitoringServiceInterceptor;

    @Mock
    DomibusMonitoringService domibusMonitoringService;

    @Mock
    AOPUtil aopUtil;

    @Test
    public void testIntercept(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final MonitoringInfoDTO monitoringInfoDTO = new MonitoringInfoDTO();
        when(joinPoint.proceed()).thenReturn(monitoringInfoDTO);

        // When
        final Object interceptedResult = domibusMonitoringServiceInterceptor.intercept(joinPoint);

        // Then
        Assertions.assertEquals(monitoringInfoDTO, interceptedResult);
    }

    @Test
    public void testInterceptWhenExtExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final DomibusMonitoringExtException domibusMonitoringExtException = new DomibusMonitoringExtException(DomibusErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(domibusMonitoringExtException);

        // When
        try {
            domibusMonitoringServiceInterceptor.intercept(joinPoint);
        } catch (DomibusMonitoringExtException e) {
            // Then
            Assertions.assertTrue(domibusMonitoringExtException == e);
            return;
        }
        Assertions.fail();
    }

    @Test
    public void testInterceptWhenCoreExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final DomibusMonitoringExtException domibusMonitoringExtException = new DomibusMonitoringExtException(DomibusErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(domibusMonitoringExtException);

        // When
        try {
            domibusMonitoringServiceInterceptor.intercept(joinPoint);
        } catch (DomibusMonitoringExtException e) {
            Assertions.assertTrue(domibusMonitoringExtException == e);
            return;
        }
        Assertions.fail();
    }
}
