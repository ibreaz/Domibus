package eu.domibus.plugin.fs.property.encryption;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.*;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSPluginPropertyEncryptionListenerTest {

    static class TestableFSPluginPropertyEncryptionListener extends FSPluginPropertyEncryptionListener {
        TestableFSPluginPropertyEncryptionListener(FSPluginProperties propertyProvider,
                                                   PasswordEncryptionExtService pluginPasswordEncryptionService,
                                                   DomibusConfigurationExtService domibusConfigurationExtService,
                                                   DomibusPropertyExtService domibusPropertyExtService,
                                                   DomainExtService domainExtService,
                                                   DomainContextExtService domainContextProvider) {
            super(propertyProvider, pluginPasswordEncryptionService, domibusConfigurationExtService, domibusPropertyExtService);
            this.domibusPropertyExtService = domibusPropertyExtService;
            this.domainsExtService = domainExtService;
            this.domainContextProvider = domainContextProvider;
        }
    }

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

    FSPluginPropertyEncryptionListener fsPluginPropertyEncryptionListener;

    @BeforeEach
    void setup() {
        fsPluginPropertyEncryptionListener = spy(new TestableFSPluginPropertyEncryptionListener(
                fsPluginProperties,
                pluginPasswordEncryptionService,
                domibusConfigurationExtService,
                domibusPropertyExtService,
                domainExtService,
                domainContextProvider
        ));
    }


    @Test
    public void encryptPasswords(@Mock DomainDTO domainDTO,
            @Mock FSPluginDomainPasswordEncryptionContext globalPasswordEncryptionContext,
            @Mock FSPluginDomainPasswordEncryptionContext domainPasswordEncryptionContext) {

        when(domibusPropertyExtService.isMultiTenantAware()).thenReturn(true);

        when(domainExtService.getDomains()).thenReturn(Collections.singletonList(domainDTO));

        doReturn(globalPasswordEncryptionContext).when(fsPluginPropertyEncryptionListener).getGlobalPasswordEncryptionContext();

        doReturn(domainPasswordEncryptionContext).when(fsPluginPropertyEncryptionListener).getDomainPasswordEncryptionContextDomain(domainDTO);

        fsPluginPropertyEncryptionListener.encryptPasswords();
        verify(pluginPasswordEncryptionService).encryptPasswordsInFile(globalPasswordEncryptionContext);
        verify(pluginPasswordEncryptionService).encryptPasswordsInFile(domainPasswordEncryptionContext);
    }
}
