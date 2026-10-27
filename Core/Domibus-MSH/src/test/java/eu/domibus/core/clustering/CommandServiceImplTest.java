package eu.domibus.core.clustering;

import eu.domibus.api.server.ServerInfoService;
import eu.domibus.core.converter.CommandCoreMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.0.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CommandServiceImplTest {

    @InjectMocks
    private CommandServiceImpl commandService;

    @Mock
    private CommandDao commandDao;

    @Mock
    private CommandCoreMapper commandCoreMapper;

    @Mock
    private ServerInfoService serverInfoService;


    @Test
    public void testCreateClusterCommand() {
        String command = "command1";
        String server = "server1";

        commandService.createClusterCommand(command, server, null);

        ArgumentCaptor<CommandEntity> entityCaptor = ArgumentCaptor.forClass(CommandEntity.class);
        verify(commandDao).create(entityCaptor.capture());
        CommandEntity entity = entityCaptor.getValue();
        assertEquals(entity.getCommandName(), command);
        assertEquals(entity.getServerName(), server);
    }

    @Test
    public void testFindCommandsByServerName() {
        String server = "server1";

        commandService.findCommandsByServerName(server);
        verify(commandDao).findCommandsByServerName(server);
    }
}
