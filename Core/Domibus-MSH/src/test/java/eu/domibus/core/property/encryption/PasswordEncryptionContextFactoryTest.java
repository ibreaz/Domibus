package eu.domibus.core.property.encryption;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordEncryptionContext;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PasswordEncryptionContextFactoryTest {

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private PasswordEncryptionService passwordEncryptionService;

    @Mock
    private DomibusRawPropertyProvider domibusRawPropertyProvider;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    PasswordEncryptionContextFactory passwordEncryptionContextFactory;

    @Test
    public void getPasswordEncryptionContextNoDomain() {
        final PasswordEncryptionContext passwordEncryptionContext = passwordEncryptionContextFactory.getPasswordEncryptionContext(null);
        Assertions.assertTrue(passwordEncryptionContext instanceof PasswordEncryptionContextGlobal);
        new PasswordEncryptionContextGlobal(passwordEncryptionService, domibusRawPropertyProvider, domibusConfigurationService, domibusPropertyProvider, globalPropertyMetadataManager);
    }

    @Test
    public void getPasswordEncryptionContextWithDomain(@Mock Domain domain) {
        final PasswordEncryptionContext passwordEncryptionContext = passwordEncryptionContextFactory.getPasswordEncryptionContext(domain);
        Assertions.assertTrue(passwordEncryptionContext instanceof PasswordEncryptionContextDomain);
        new PasswordEncryptionContextDomain(passwordEncryptionService, domibusRawPropertyProvider, domibusConfigurationService, domibusPropertyProvider, globalPropertyMetadataManager, domain);
    }
}
