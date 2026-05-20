package eu.domibus.plugin.fs.property.encryption;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.*;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.Collections;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSPluginPropertyEncryptionListenerTest {

    @Mock
    protected PasswordEncryptionExtService pluginPasswordEncryptionService;

    @Mock
    protected FSPluginProperties fsPluginProperties;

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected DomainContextExtService domainContextProvider;

    @InjectMocks
    FSPluginPropertyEncryptionListener fsPluginPropertyEncryptionListener;


    @Test
    @Disabled("EDELIVERY-16641")
    public void encryptPasswords(@Mock DomainDTO domainDTO,
            @Mock FSPluginDomainPasswordEncryptionContext globalPasswordEncryptionContext,
            @Mock FSPluginDomainPasswordEncryptionContext domainPasswordEncryptionContext) {

        when(domibusPropertyExtService.isMultiTenantAware()).thenReturn(true);

        when(domainExtService.getDomains()).thenReturn(Collections.singletonList(domainDTO));

        when(fsPluginPropertyEncryptionListener.getGlobalPasswordEncryptionContext()).thenReturn(globalPasswordEncryptionContext);

        when(fsPluginPropertyEncryptionListener.getDomainPasswordEncryptionContextDomain(domainDTO)).thenReturn(domainPasswordEncryptionContext);

        fsPluginPropertyEncryptionListener.encryptPasswords();
        verify(pluginPasswordEncryptionService).encryptPasswordsInFile(globalPasswordEncryptionContext);
        verify(pluginPasswordEncryptionService).encryptPasswordsInFile(domainPasswordEncryptionContext);
    }
}
