package eu.domibus.core.plugin.routing;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageFilterUpdatedCommandTaskTest {

    @InjectMocks
    MessageFilterUpdatedCommandTask messageFilterUpdatedCommandTask;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected RoutingService routingService;

    @Test
    public void canHandle() {
        assertTrue(messageFilterUpdatedCommandTask.canHandle(Command.MESSAGE_FILTER_UPDATE));
    }

    @Test
    public void execute() {
        messageFilterUpdatedCommandTask.execute(null);
        verify(routingService).invalidateBackendFiltersCache();

    }
}
