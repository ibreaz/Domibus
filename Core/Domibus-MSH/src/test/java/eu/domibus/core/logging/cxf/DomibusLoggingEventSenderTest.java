package eu.domibus.core.logging.cxf;

import org.apache.cxf.ext.logging.event.LogEvent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.Logger;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1.4
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusLoggingEventSenderTest {

    @InjectMocks
    DomibusLoggingEventSender domibusLoggingEventSender;

    @Mock
    DomibusLoggingEventHelper domibusLoggingEventHelper;

    @Test
    public void test_getLogMessage(final @Mock LogEvent logEvent) {

        when(domibusLoggingEventSender.checkIfStripPayloadPossible()).thenReturn(true);

        when(domibusLoggingEventSender.isCxfLoggingInfoEnabled()).thenReturn(true);

        //tested method
        domibusLoggingEventSender.getLogMessage(logEvent);
        verify(domibusLoggingEventHelper).stripPayload(any(LogEvent.class));
    }

    @Test
    public void test_checkIfStripPayloadPossible(final @Mock Logger logger) {
        ReflectionTestUtils.setField(domibusLoggingEventSender, "printPayload", true);

        //tested method
        Assertions.assertFalse(domibusLoggingEventSender.checkIfStripPayloadPossible());
    }
}
