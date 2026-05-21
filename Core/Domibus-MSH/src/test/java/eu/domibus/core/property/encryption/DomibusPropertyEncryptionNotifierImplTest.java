package eu.domibus.core.property.encryption;

import eu.domibus.plugin.encryption.PluginPropertyEncryptionListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyEncryptionNotifierImplTest {

    @InjectMocks
    protected DomibusPropertyEncryptionNotifierImpl domibusPropertyEncryptionNotifier;

    @Test
    public void signalEncryptPasswords(@Mock PluginPropertyEncryptionListener pluginPropertyEncryptionListener) {
        domibusPropertyEncryptionNotifier.signalEncryptPasswords();
        verify(pluginPropertyEncryptionListener, never()).encryptPasswords();
    }
}
