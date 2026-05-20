package eu.domibus.core.clustering;

import eu.domibus.api.server.ServerInfoService;
import eu.domibus.core.converter.CommandCoreMapper;
import eu.domibus.ext.services.CommandExtTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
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
    @Disabled("EDELIVERY-16641")
    public void testCreateClusterCommand() {
        String command = "command1";
        String server = "server1";

        commandService.createClusterCommand(command, server, null);
        CommandEntity entity = null;

        assertEquals(entity.getCommandName(), command);
        assertEquals(entity.getServerName(), server);
        verify(commandDao).create(entity = any());
    }

    @Test
    public void testFindCommandsByServerName() {
        String server = "server1";

        commandService.findCommandsByServerName(server);
        verify(commandDao).findCommandsByServerName(server);
    }
}
