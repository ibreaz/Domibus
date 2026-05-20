package eu.domibus.core.property;

import org.apache.commons.lang3.StringUtils;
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
import jakarta.servlet.ServletContext;

import java.io.InputStream;
import java.io.PrintStream;
import java.util.Properties;
import java.util.ResourceBundle;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Disabled
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusConfigLocationProviderTest {

    @InjectMocks
    DomibusConfigLocationProvider domibusConfigLocationProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void getDomibusConfigLocation(@Mock ServletContext servletContext) {
        try (MockedStatic mockStaticSystem = mockStatic(System.class)) {
//            mockStaticSystem.when(() -> System.getProperty(nullable(String.class))).thenAnswer(invocation -> {
//                String key = invocation.getArgument(0);
//                if (StringUtils.contains(key, "domibus.config.location")) {
//                    return systemConfigLocation;
//
//                }
//                ;
//                return null;
//            });
            mockStaticSystem.when(() -> System.mapLibraryName(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.loadLibrary(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.load(nullable(String.class))).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.runFinalization()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.gc()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.exit(anyInt())).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getLogger(nullable(String.class), nullable(ResourceBundle.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getLogger(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getenv()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getenv(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.clearProperty(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setProperty(nullable(String.class), nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getProperty(nullable(String.class), nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setProperties(nullable(Properties.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.lineSeparator()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getProperties()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.identityHashCode(nullable(java.lang.Object.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.arraycopy(nullable(java.lang.Object.class), anyInt(), nullable(java.lang.Object.class), anyInt(), anyInt())).thenCallRealMethod();
            mockStaticSystem.when(() -> System.nanoTime()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.currentTimeMillis()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getSecurityManager()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setSecurityManager(nullable(java.lang.SecurityManager.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.inheritedChannel()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.console()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setErr(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setOut(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setIn(nullable(InputStream.class))).thenCallRealMethod();
            String systemConfigLocation = "systemConfigLocation";


            Assertions.assertTrue(domibusConfigLocationProvider.getDomibusConfigLocation().contains(systemConfigLocation));
        }
    }
}
