package eu.domibus.core.property.encryption.plugin;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.property.encryption.PasswordEncryptionContext;
import eu.domibus.api.property.encryption.PasswordEncryptionResult;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.property.encryption.PasswordEncryptionContextFactory;
import eu.domibus.ext.services.PluginPasswordEncryptionContext;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.ext.domain.DomainDTO.DEFAULT_DOMAIN;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PasswordEncryptionExtServiceImplTest {

    @InjectMocks
    protected PasswordEncryptionExtServiceImpl passwordEncryptionExtService;

    @Mock
    protected PasswordEncryptionService passwordEncryptionService;

    @Mock
    protected PasswordDecryptionService passwordDecryptionService;

    @Mock
    protected PasswordEncryptionContextFactory passwordEncryptionContextFactory;

    @Mock
    protected DomibusCoreMapper coreMapper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void encryptPasswordsInFilePositive(@Mock PluginPasswordEncryptionContext pluginPasswordEncryptionContext,
            @Mock Domain domain,
            @Mock PasswordEncryptionContext passwordEncryptionContext) {

        when(pluginPasswordEncryptionContext.isEncryptionActive()).thenReturn(true);

//        when(pluginPasswordEncryptionContext.getConfigurationFile()).thenReturn("conf.properties");

        when(coreMapper.domainDTOToDomain(pluginPasswordEncryptionContext.getDomain())).thenReturn(domain);

        when(passwordEncryptionContextFactory.getPasswordEncryptionContext(domain)).thenReturn(passwordEncryptionContext);

        passwordEncryptionExtService.encryptPasswordsInFile(pluginPasswordEncryptionContext);
        verify(passwordEncryptionService).encryptPasswords(any(PasswordEncryptionContext.class));
    }

    @Test
    public void encryptPasswordsInFileNoFile(@Mock PluginPasswordEncryptionContext pluginPasswordEncryptionContext,
            @Mock Domain domain,
            @Mock PasswordEncryptionContext passwordEncryptionContext,
            @Mock PluginPasswordEncryptionContextDelegate pluginPasswordEncryptionContextDelegate) {

        when(pluginPasswordEncryptionContext.isEncryptionActive()).thenReturn(true);

        when(pluginPasswordEncryptionContext.getConfigurationFile()).thenReturn(null);

        passwordEncryptionExtService.encryptPasswordsInFile(pluginPasswordEncryptionContext);
        verify(passwordEncryptionService, never()).encryptPasswords(pluginPasswordEncryptionContextDelegate);
    }

    @Test
    public void encryptPasswordsInFileNotActive(@Mock PluginPasswordEncryptionContext pluginPasswordEncryptionContext,
            @Mock Domain domain,
            @Mock PasswordEncryptionContext passwordEncryptionContext,
            @Mock PluginPasswordEncryptionContextDelegate pluginPasswordEncryptionContextDelegate) {

        when(pluginPasswordEncryptionContext.isEncryptionActive()).thenReturn(false);

        passwordEncryptionExtService.encryptPasswordsInFile(pluginPasswordEncryptionContext);
        verify(passwordEncryptionService, never()).encryptPasswords(pluginPasswordEncryptionContextDelegate);
    }

    @Test
    public void isValueEncrypted() {
        String propertyValue = "";

        passwordEncryptionExtService.isValueEncrypted(propertyValue);
        verify(passwordEncryptionService).isValueEncrypted(propertyValue);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void encryptProperty(@Mock String propertyName,
            @Mock String encryptedFormatValue,
            @Mock Domain domain,
            @Mock PasswordEncryptionResult passwordEncryptionResult) {

        when(coreMapper.domainDTOToDomain(DEFAULT_DOMAIN)).thenReturn(domain);

        when(passwordEncryptionService.encryptProperty(domain, propertyName, encryptedFormatValue)).thenReturn(passwordEncryptionResult);

        passwordEncryptionExtService.encryptProperty(DEFAULT_DOMAIN, propertyName, encryptedFormatValue);
        verify(coreMapper).passwordEncryptionResultToPasswordEncryptionResultDTO(passwordEncryptionResult);
    }
}
