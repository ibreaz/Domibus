package eu.domibus.core.property.encryption;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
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

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PasswordEncryptionContextDomainTest {

    @Mock
    private Domain domain;

    @Mock
    private PasswordEncryptionService passwordEncryptionService;

    @Mock
    private DomibusRawPropertyProvider domibusRawPropertyProvider;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @InjectMocks
    private PasswordEncryptionContextDomain passwordEncryptionContextDomain;

    @Test
    public void isPasswordEncryptionActive() {

        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE)).thenReturn(true);

        Assertions.assertTrue(passwordEncryptionContextDomain.isPasswordEncryptionActive());
    }

    @Test
    public void getProperty() {
        String myProperty = "myProperty";
        passwordEncryptionContextDomain.getProperty(myProperty);
        verify(domibusRawPropertyProvider).getRawPropertyValue(domain, myProperty);
    }

    @Test
    public void getConfigurationFileName() {
        String myConfFile = "myConfFile";
        when(domibusConfigurationService.getConfigurationFileName(domain)).thenReturn(myConfFile);

        Assertions.assertEquals(myConfFile, passwordEncryptionContextDomain.getConfigurationFileName());
    }
}
