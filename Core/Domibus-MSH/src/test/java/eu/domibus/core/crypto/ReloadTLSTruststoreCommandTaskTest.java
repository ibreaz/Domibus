package eu.domibus.core.crypto;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ReloadTLSTruststoreCommandTaskTest {

    @InjectMocks
    ReloadTLSTruststoreCommandTask reloadTLSTruststoreCommandTask;

    @Mock
    TLSMshCertificateManagerHelper tlsMshCertificateManagerHelper;

    @Mock
    DomainContextProvider domainContextProvider;

    @Test
    public void canHandle() {
        assertTrue(reloadTLSTruststoreCommandTask.canHandle(Command.RELOAD_TLS_TRUSTSTORE));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(reloadTLSTruststoreCommandTask.canHandle("another_command"));
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void execute(@Mock Domain domain, @Mock String domainCode) {

        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);

        when(domain.getCode()).thenReturn(domainCode);

        reloadTLSTruststoreCommandTask.execute(new HashMap<>());
        verify(tlsMshCertificateManagerHelper).resetCache(domainCode);
    }
}
