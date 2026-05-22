package eu.domibus.core.logging;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LoggingSetLevelCommandTaskTest {

    @InjectMocks
    LoggingSetLevelCommandTask loggingSetLevelCommandTask;

    @Mock
    protected LoggingService loggingService;

    @Test
    public void canHandle() {
        assertTrue(loggingSetLevelCommandTask.canHandle(Command.LOGGING_SET_LEVEL));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(loggingSetLevelCommandTask.canHandle("anothercommand"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void execute() {
        final Map<String, String> commandProperties = new HashMap<>();
        final String level = "DEBUG";
        final String name = "eu.domibus";
        commandProperties.put(CommandProperty.LOG_LEVEL, level);
        commandProperties.put(CommandProperty.LOG_NAME, name);

        loggingSetLevelCommandTask.execute(commandProperties);
        final String nameActual, levelActual;
        verify(loggingService).setLoggingLevel(nameActual = any(), levelActual = any());
        Assertions.assertEquals(level, levelActual);
        Assertions.assertEquals(name, nameActual);


    }
}
