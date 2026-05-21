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
    @Disabled("EDELIVERY-16641")
    public void test_getLogMessage_StripHeadersPayload(final @Mock LogEvent logEvent) {

        when(wsPluginLoggingEventSender.isCxfLoggingInfoEnabled()).thenReturn(true);

        when(wsPluginLoggingEventSender.checkIfStripPayloadPossible()).thenReturn(true);

        //tested method
        wsPluginLoggingEventSender.getLogMessage(logEvent);
//        verify(wsPluginLoggingEventHelper).stripHeaders(any(class));
//        verify(wsPluginLoggingEventHelper).stripPayload(any(class));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_checkIfApacheCxfLoggingInfoEnabled(final @Mock Logger logger) {
        try (MockedStatic mockStaticLoggerFactory = mockStatic(LoggerFactory.class)) {
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getLogger(nullable(java.lang.String.class))).thenAnswer(invocation -> logger);
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getProvider()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getILoggerFactory()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getLogger(nullable(java.lang.Class.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.failedBinding(nullable(java.lang.Throwable.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.findPossibleStaticLoggerBinderPathSet()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.loadExplicitlySpecified(nullable(java.lang.ClassLoader.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.reset()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.findServiceProviders()).thenCallRealMethod();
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
