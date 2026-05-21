package eu.domibus.core.crypto;

import eu.domibus.api.cluster.Command;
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

/**
 * @author Ionut Breaz
 * @since 5.2
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ReloadTLSGenericTruststoreCommandTaskTest {

    @InjectMocks
    ReloadTLSGenericTruststoreCommandTask reloadTLSGenericTruststoreCommandTask;

    @Mock
    TLSGenericCertificateManagerHelper tlsGenericCertificateManagerHelper;

    @Test
    public void canHandle() {
        assertTrue(reloadTLSGenericTruststoreCommandTask.canHandle(Command.RELOAD_TLS_GENERIC_TRUSTSTORE));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(reloadTLSGenericTruststoreCommandTask.canHandle("another_command"));
    }

    @Test
    public void execute() {
        reloadTLSGenericTruststoreCommandTask.execute(new HashMap<>());
        verify(tlsGenericCertificateManagerHelper).resetCache();
    }
}
