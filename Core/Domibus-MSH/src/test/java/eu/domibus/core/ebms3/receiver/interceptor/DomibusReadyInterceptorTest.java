package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.core.ebms3.receiver.interceptor.DomibusReadyInterceptor;
import eu.domibus.core.status.DomibusStatusService;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusReadyInterceptorTest {

    @Mock
    private DomibusStatusService domibusStatusService;

    @InjectMocks
    private DomibusReadyInterceptor domibusReadyInterceptor;

    @Test
    void isReady() {
        when(domibusStatusService.isNotReady()).thenReturn(true);
        Assertions.assertThrows(Fault. class, () -> domibusReadyInterceptor.handleMessage(new MessageImpl()));
    }

}
