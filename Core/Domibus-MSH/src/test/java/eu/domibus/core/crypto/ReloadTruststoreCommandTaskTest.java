package eu.domibus.core.crypto;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ReloadTruststoreCommandTaskTest {

    @InjectMocks
    ReloadTruststoreCommandTask reloadTruststoreCommandTask;

    @Mock
    protected MultiDomainCryptoService multiDomainCryptoService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Test
    public void canHandle() {
        assertTrue(reloadTruststoreCommandTask.canHandle(Command.RELOAD_TRUSTSTORE));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(reloadTruststoreCommandTask.canHandle("anothercommand"));
    }

    @Test
    public void execute(@Mock Domain domain) {

        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        reloadTruststoreCommandTask.execute(new HashMap<>());
        verify(multiDomainCryptoService).resetTrustStore(domain);
    }

}
