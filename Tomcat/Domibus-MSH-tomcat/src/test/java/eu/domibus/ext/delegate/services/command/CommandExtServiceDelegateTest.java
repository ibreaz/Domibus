package eu.domibus.ext.delegate.services.command;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.messaging.MessageConstants;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CommandExtServiceDelegateTest {

    @InjectMocks
    private CommandExtServiceDelegate commandExtServiceDelegate;

    @Mock
    protected SignalService signalService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void signalCommand(@Mock Domain currentDomain) {
        Map<String, String> properties = new HashMap<>();
        String commandName = "mycommand";
        String domain = "mydomain";
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(currentDomain);
        when(currentDomain.getCode()).thenReturn(domain);

        commandExtServiceDelegate.executeCommand(commandName, properties);
        properties.put(Command.COMMAND, commandName);
        properties.put(MessageConstants.DOMAIN, domain);

        Map<String, String> commandProperties = null;

        assertEquals(commandName, commandProperties.get(Command.COMMAND));
        assertEquals(domain, commandProperties.get(MessageConstants.DOMAIN));
//        verify(signalService).sendMessage(commandProperties = any());
    }
}
