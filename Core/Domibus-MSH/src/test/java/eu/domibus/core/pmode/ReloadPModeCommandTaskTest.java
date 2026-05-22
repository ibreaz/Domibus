package eu.domibus.core.pmode;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;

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
public class ReloadPModeCommandTaskTest {

    @InjectMocks
    ReloadPModeCommandTask reloadPModeCommandTask;

    @Mock
    protected PModeProvider pModeProvider;

    @Mock
    protected MultiDomainCryptoService multiDomainCryptoService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusLocalCacheService domibusCacheService;

    @Test
    public void canHandle() {
        assertTrue(reloadPModeCommandTask.canHandle(Command.RELOAD_PMODE));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(reloadPModeCommandTask.canHandle("anothercommand"));
    }

    @Test
    public void execute(@Mock Domain domain) {

        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        reloadPModeCommandTask.execute(new HashMap<>());
        verify(pModeProvider).refresh();
        verify(multiDomainCryptoService).resetTrustStore(domain);
    }
}
