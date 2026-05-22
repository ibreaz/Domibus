package eu.domibus.core.logging;

import eu.domibus.api.cluster.Command;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LoggingResetCommandTaskTest {

    @InjectMocks
    LoggingResetCommandTask loggingResetCommandTask;

    @Mock
    protected LoggingService loggingService;

    @Test
    public void canHandle() {
        assertTrue(loggingResetCommandTask.canHandle(Command.LOGGING_RESET));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(loggingResetCommandTask.canHandle("anothercommand"));
    }

    @Test
    public void execute() {
        loggingResetCommandTask.execute(null);
        verify(loggingService).resetLogging();
    }
}
