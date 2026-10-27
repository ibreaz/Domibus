package eu.domibus.core.logging;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.File;
import java.util.Objects;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * Created by Cosmin Baciu on 12-Oct-16.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LogbackLoggingConfiguratorTest {

    private static final String DOMIBUS_CONFIG_LOCATION = File.separator + "user";

    private LogbackLoggingConfigurator logbackLoggingConfigurator;

    @BeforeEach
    public void setUp() {
        // LogbackLoggingConfigurator is a plain POJO with no injectable collaborators - construct it directly
        // instead of via @InjectMocks (its constructor args are a String and a boolean, neither of which
        // Mockito can meaningfully @Mock).
        logbackLoggingConfigurator = new LogbackLoggingConfigurator(DOMIBUS_CONFIG_LOCATION, false);
    }

    @Test
    public void testConfigureLoggingWithCustomFile() {
        LogbackLoggingConfigurator spyConfigurator = spy(logbackLoggingConfigurator);
        doReturn("/user/logback-test.xml").when(spyConfigurator).getDefaultLogbackConfigurationFile();

        System.setProperty("logback.configurationFile", "/user/mylogback.xml");
        try {
            spyConfigurator.configureLogging();

            ArgumentCaptor<String> fileLocationCaptor = ArgumentCaptor.forClass(String.class);
            verify(spyConfigurator).configureLogging(fileLocationCaptor.capture());
            Assertions.assertEquals("/user/mylogback.xml", fileLocationCaptor.getValue());
        } finally {
            System.clearProperty("logback.configurationFile");
        }
    }

    @Test
    public void testConfigureLoggingWithTheDefaultLogbackConfigurationFile() {
        LogbackLoggingConfigurator spyConfigurator = spy(logbackLoggingConfigurator);
        doReturn("/user/logback-test.xml").when(spyConfigurator).getDefaultLogbackConfigurationFile();

        System.clearProperty("logback.configurationFile"); // ensure no custom override is active

        spyConfigurator.configureLogging();

        ArgumentCaptor<String> fileLocationCaptor = ArgumentCaptor.forClass(String.class);
        verify(spyConfigurator).configureLogging(fileLocationCaptor.capture());
        Assertions.assertEquals("/user/logback-test.xml", fileLocationCaptor.getValue());
    }

    @Test
    public void testConfigureLoggingWithEmptyConfigLocation() {
        LogbackLoggingConfigurator spyConfigurator = spy(logbackLoggingConfigurator);

        spyConfigurator.configureLogging(null);

        verify(spyConfigurator, never()).configureLogback(anyString());
    }

    @Test
    public void testConfigureLoggingWithMissingLogFile() {
        LogbackLoggingConfigurator spyConfigurator = spy(logbackLoggingConfigurator);

        // an absolute path that does not exist on disk
        spyConfigurator.configureLogging("/user/logback-test.xml");

        verify(spyConfigurator, never()).configureLogback(anyString());
    }

    @Test
    public void testConfigureLoggingWithExistingLogFile() {
        LogbackLoggingConfigurator spyConfigurator = spy(logbackLoggingConfigurator);
        String existingLogbackFile = Objects.requireNonNull(getClass().getResource("/logback-test.xml")).getPath();

        spyConfigurator.configureLogging(existingLogbackFile);

        verify(spyConfigurator).configureLogback(existingLogbackFile);
    }

    @Test
    public void testGetDefaultLogbackConfigurationFileWithConfiguredDomibusLocation() {
        String defaultLogbackConfigurationFile = logbackLoggingConfigurator.getDefaultLogbackConfigurationFile();

        Assertions.assertEquals(File.separator + "user" + File.separator + "logback.xml", defaultLogbackConfigurationFile);
    }

    @Test
    public void testGetDefaultLogbackFilePathWithMissingDomibusLocation() {
        logbackLoggingConfigurator.domibusConfigLocation = null;

        Assertions.assertNull(logbackLoggingConfigurator.getDefaultLogbackConfigurationFile());
    }

}
