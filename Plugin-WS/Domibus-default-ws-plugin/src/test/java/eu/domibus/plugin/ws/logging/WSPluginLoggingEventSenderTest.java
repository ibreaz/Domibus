package eu.domibus.plugin.ws.logging;

import org.apache.cxf.ext.logging.event.LogEvent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1.4
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginLoggingEventSenderTest {

    @Mock
    WSPluginLoggingEventHelper wsPluginLoggingEventHelper;

    @InjectMocks
    WSPluginLoggingEventSender wsPluginLoggingEventSender;

    @Test
    public void test_getLogMessage_StripHeadersPayload(final @Mock LogEvent logEvent) {

        WSPluginLoggingEventSender spySender = spy(wsPluginLoggingEventSender);
        doReturn(true).when(spySender).isCxfLoggingInfoEnabled();
        doReturn(true).when(spySender).checkIfStripPayloadPossible();

        //tested method
        spySender.getLogMessage(logEvent);
//        verify(wsPluginLoggingEventHelper).stripHeaders(any(class));
//        verify(wsPluginLoggingEventHelper).stripPayload(any(class));
    }

    @Test
    public void test_checkIfApacheCxfLoggingInfoEnabled(final @Mock Logger logger) {
        try (MockedStatic<LoggerFactory> mockStaticLoggerFactory = mockStatic(LoggerFactory.class)) {
            mockStaticLoggerFactory.when(() -> LoggerFactory.getLogger(nullable(String.class))).thenReturn(logger);
            when(logger.isInfoEnabled()).thenReturn(true);

            //tested method
            Assertions.assertTrue(wsPluginLoggingEventSender.isCxfLoggingInfoEnabled());
        }
    }

    @Test
    public void test_checkIfStripPayloadPossible(final @Mock Logger logger) {
        ReflectionTestUtils.setField(wsPluginLoggingEventSender, "printPayload", true);

        //tested method
        Assertions.assertFalse(wsPluginLoggingEventSender.checkIfStripPayloadPossible());
    }
}
