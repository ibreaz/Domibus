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

}
