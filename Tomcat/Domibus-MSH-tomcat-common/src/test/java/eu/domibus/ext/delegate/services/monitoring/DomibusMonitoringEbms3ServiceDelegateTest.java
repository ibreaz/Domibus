package eu.domibus.ext.delegate.services.monitoring;

import eu.domibus.api.monitoring.DomibusMonitoringService;
import eu.domibus.api.monitoring.domain.DataBaseInfo;
import eu.domibus.api.monitoring.domain.JmsBrokerInfo;
import eu.domibus.api.monitoring.domain.MonitoringInfo;
import eu.domibus.api.monitoring.domain.MonitoringStatus;
import eu.domibus.ext.delegate.mapper.MonitoringExtMapper;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.DomibusMonitoringExtException;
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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusMonitoringEbms3ServiceDelegateTest {

    @InjectMocks
    DomibusMonitoringServiceDelegate domibusMonitoringServiceDelegate;

    @Mock
    DomibusMonitoringService domibusMonitoringService;

    @Mock
    MonitoringExtMapper monitoringExtMapper;

    @Test
    public void getDomibusStatusTest() {
        DataBaseInfo dataBaseInfo = new DataBaseInfo();
        dataBaseInfo.setName("Database");
        dataBaseInfo.setStatus(MonitoringStatus.NORMAL);
        JmsBrokerInfo jmsBrokerInfo = new JmsBrokerInfo();
        jmsBrokerInfo.setName("JMS Broker");
        jmsBrokerInfo.setStatus(MonitoringStatus.NORMAL);
        MonitoringInfo monitoringInfo = new MonitoringInfo();
        List<String> filter = new ArrayList<>();
        filter.add("db");
        when(domibusMonitoringService.getMonitoringDetails(filter)).thenReturn(monitoringInfo);

        // When
        domibusMonitoringServiceDelegate.getMonitoringDetails(filter);
        verify(domibusMonitoringService).getMonitoringDetails(filter);
        verify(monitoringExtMapper).monitoringInfoToMonitoringInfoDTO(monitoringInfo);

    }

    @Test
    public void testDomibusMonitoringExtException() {
        // Given
        final DomibusMonitoringExtException domibusMonitoringExtException = new DomibusMonitoringExtException(DomibusErrorCode.DOM_001, "test");
        List<String> filter = new ArrayList<>();
        filter.add("db");
        when(domibusMonitoringService.getMonitoringDetails(filter)).thenThrow(domibusMonitoringExtException);

        // When
        try {
            domibusMonitoringServiceDelegate.getMonitoringDetails(filter);
            Assertions.fail();
        } catch (DomibusMonitoringExtException e) {
            // Then
            Assertions.assertSame(domibusMonitoringExtException, e);
        }
    }
}
