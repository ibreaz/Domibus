package eu.domibus.ext.rest;

import eu.domibus.ext.domain.monitoring.MonitoringInfoDTO;
import eu.domibus.ext.exceptions.DomibusMonitoringExtException;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.DomibusMonitoringExtService;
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
public class DomibusMonitoringExtResourceTest {

    @InjectMocks
    DomibusMonitoringExtResource domibusMonitoringExtResource;

    @Mock
    DomibusMonitoringExtService domibusMonitoringExtService;

    @Mock
    ExtExceptionHelper extExceptionHelper;

    @Test
    public void getDomibusStatusTest() throws DomibusMonitoringExtException {
        MonitoringInfoDTO monitoringInfoDTO = new MonitoringInfoDTO();
        List<String> filter = new ArrayList<>();
        filter.add("db");
        when(domibusMonitoringExtService.getMonitoringDetails(filter)).thenReturn(monitoringInfoDTO);

        final MonitoringInfoDTO responseList = domibusMonitoringExtResource.getMonitoringDetails(filter);

        Assertions.assertNotNull(responseList);
    }

    @Test
    public void test_handleDomibusMonitoringExtException() {
        //tested method
        DomibusMonitoringExtException e = new DomibusMonitoringExtException(new Throwable());
        domibusMonitoringExtResource.handleDomibusMonitoringExtException(e);
        verify(extExceptionHelper).handleExtException(e);
    }

}

