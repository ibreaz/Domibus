package eu.domibus.core.logging;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.core.property.PropertyUtils;
import mockit.Capturing;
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

import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import java.util.ResourceBundle;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Created by Cosmin Baciu on 12-Oct-16.
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class LogbackLoggingConfiguratorTest {

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    String domibusConfigLocation = File.separator + "user";

    @InjectMocks
    LogbackLoggingConfigurator logbackLoggingConfigurator;

    @Mock
    boolean singleTenancy;


    @Test
    @Disabled("EDELIVERY-16641")
    public void testConfigureLoggingWithCustomFile() {
        try (MockedStatic mockStaticSystem = mockStatic(System.class)) {
            mockStaticSystem.when(() -> System.getProperty(nullable(String.class))).thenAnswer(invocation -> "/user/mylogback.xml");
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
//            mockStaticSystem.when(() -> System.getSecurityManager()).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.setSecurityManager(nullable(java.lang.SecurityManager.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.inheritedChannel()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.console()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setErr(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setOut(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setIn(nullable(InputStream.class))).thenCallRealMethod();

            when(logbackLoggingConfigurator.getDefaultLogbackConfigurationFile()).thenReturn("/user/logback-test.xml");

            logbackLoggingConfigurator.configureLogging();
            String fileLocation = null;

            Assertions.assertEquals("/user/mylogback.xml", fileLocation);
            verify(logbackLoggingConfigurator).configureLogging(fileLocation = any());
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testConfigureLoggingWithTheDefaultLogbackConfigurationFile() {
        try (MockedStatic mockStaticSystem = mockStatic(System.class)) {
            mockStaticSystem.when(() -> System.getProperty(nullable(String.class))).thenAnswer(invocation -> null);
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
//            mockStaticSystem.when(() -> System.getSecurityManager()).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.setSecurityManager(nullable(java.lang.SecurityManager.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.inheritedChannel()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.console()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setErr(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setOut(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setIn(nullable(InputStream.class))).thenCallRealMethod();

            when(logbackLoggingConfigurator.getDefaultLogbackConfigurationFile()).thenReturn("/user/logback-test.xml");

            logbackLoggingConfigurator.configureLogging();
            String fileLocation = null;

            Assertions.assertEquals("/user/logback-test.xml", fileLocation);
            verify(logbackLoggingConfigurator).configureLogging(fileLocation = any());
        }
    }

    @Test
    public void testConfigureLoggingWithEmptyConfigLocation(final @Capturing Logger log) {
        logbackLoggingConfigurator.configureLogging(null);
        log.warn(anyString());
    }

    @Test
    public void testConfigureLoggingWithMissingLogFile(@Mock File file) {
        new File(anyString()).exists();

        logbackLoggingConfigurator.configureLogging("/user/logback-test.xml");
        verify(logbackLoggingConfigurator, never()).configureLogback(anyString());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testConfigureLoggingWithExistingLogFile(@Mock File file, @Mock PropertyUtils propertyUtils) {
        /* PropertyUtils.getPropertyValue(anyString, (Optional<Path>) any);
         result = "";*/

        new File(anyString()).exists();
//        when(logbackLoggingConfigurator.configureLogback(anyString())).thenReturn(null);

        logbackLoggingConfigurator.configureLogging("/user/logback-test.xml");
        verify(logbackLoggingConfigurator).configureLogback(anyString());
    }

    @Test
    public void testGetDefaultLogbackConfigurationFileWithConfiguredDomibusLocation() {
        String defaultLogbackConfigurationFile = logbackLoggingConfigurator.getDefaultLogbackConfigurationFile();

        Assertions.assertEquals(File.separator + "user" + File.separator + "logback.xml", defaultLogbackConfigurationFile);
    }

    @Test
    public void testGetDefaultLogbackFilePathWithMissingDomibusLocation(final @Capturing Logger log) {
        logbackLoggingConfigurator.domibusConfigLocation = null;
        logbackLoggingConfigurator.getDefaultLogbackConfigurationFile();
        log.error(anyString());
    }

}
