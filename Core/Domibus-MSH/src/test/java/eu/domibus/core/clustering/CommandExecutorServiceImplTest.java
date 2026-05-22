package eu.domibus.core.clustering;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.cluster.CommandService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.ext.services.CommandExtTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @author Cosmin Baciu
 * @since 4.2
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CommandExecutorServiceImplTest {

    private CommandExecutorServiceImpl commandExecutorService;

    @Mock
    private CommandService commandService;

    @Mock
    private ServerInfoService serverInfoService;

    @Mock
    private DomibusTaskExecutor domainTaskExecutor;

    Map<String, String> commandProperties = new HashMap<>();

    @BeforeEach
    void setUp() {
        commandExecutorService = new CommandExecutorServiceImpl(commandService, serverInfoService, new ArrayList<>(), new ArrayList<>());
        commandProperties.put(CommandProperty.ORIGIN_SERVER, "server1");
    }

    @Test
    public void testExecuteCommands(@Mock Command command1, @Mock Command command2) {
        String server1 = "server1";
        List<Command> commands = new ArrayList<>();
        commands.add(command1);
        commands.add(command2);
        when(command1.getCommandName()).thenReturn(Command.RELOAD_PMODE);
        when(command2.getCommandName()).thenReturn(Command.RELOAD_TRUSTSTORE);
        when(commandService.findCommandsByServerName(server1)).thenReturn(commands);

        commandExecutorService.executeCommands(server1);
        commandExecutorService.executeAndDeleteCommand(command1);

        commandExecutorService.executeAndDeleteCommand(command2);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void executeCommand(@Mock Domain domain,
            @Mock CommandTask commandTask) {
        String command = "mycommand";
        when(commandExecutorService.skipCommandSameServer(command, commandProperties)).thenReturn(false);
        when(commandExecutorService.getCommandTask(command)).thenReturn(commandTask);

        commandExecutorService.executeCommand(command, commandProperties);

        commandExecutorService.getPluginCommand(command);
        verify(commandTask, never()).execute(commandProperties);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void executePluginCommand(@Mock CommandExtTask commandTask) {
        String command = "mycommand";
        when(commandExecutorService.skipCommandSameServer(command, commandProperties)).thenReturn(false);
        when(commandExecutorService.getCommandTask(command)).thenReturn(null);
        when(commandExecutorService.getPluginCommand(command)).thenReturn(commandTask);

        commandExecutorService.executeCommand(command, commandProperties);
        verify(commandTask).execute(commandProperties);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void executeAndDeleteCommand(@Mock Command commandTask) {

        commandExecutorService.executeAndDeleteCommand(commandTask);
        verify(commandService).deleteCommand(commandTask.getEntityId());
        verify(commandExecutorService).executeCommand(commandTask.getCommandName(), commandTask.getCommandProperties());
    }

    @Test
    public void skipCommandSameServer(@Mock CommandExtTask commandTask) {
        String command = "mycommand";
        String originServerName = "server1";
        commandProperties.get(CommandProperty.ORIGIN_SERVER);
        when(serverInfoService.getServerName()).thenReturn(originServerName);

        assertTrue(commandExecutorService.skipCommandSameServer(command, commandProperties));
    }

    @Test
    public void skipCommandSameServer_NullCommandProperties(@Mock CommandExtTask commandTask) {
        String command = "mycommand";

        assertTrue(commandExecutorService.skipCommandSameServer(command, null));
    }

    @Test
    @Disabled
    public void skipCommandSameServer_NullOriginServerProperty(@Mock CommandExtTask commandTask) {
        String command = "mycommand";
        commandProperties.put(CommandProperty.ORIGIN_SERVER, null);

        assertTrue(commandExecutorService.skipCommandSameServer(command, commandProperties));
    }

    @Test
    public void skipCommandSameServer_BlankOriginServerProperty(@Mock CommandExtTask commandTask) {
        String command = "mycommand";
        commandProperties.put(CommandProperty.ORIGIN_SERVER, " ");
        assertTrue(commandExecutorService.skipCommandSameServer(command, commandProperties));
    }

    @Test
    public void skipCommandSameServer_DoesNotSkipOnSeparateServer(@Mock CommandExtTask commandTask) {
        String command = "mycommand";
        when(serverInfoService.getServerName()).thenReturn("server2");

        assertFalse(commandExecutorService.skipCommandSameServer(command, commandProperties));
    }
}
