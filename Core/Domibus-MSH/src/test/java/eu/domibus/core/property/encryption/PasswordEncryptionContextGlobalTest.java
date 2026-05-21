package eu.domibus.core.property.encryption;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordEncryptionContextAbstract;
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

import java.io.File;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PASSWORD_ENCRYPTION_KEY_LOCATION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PasswordEncryptionContextGlobalTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private PasswordEncryptionService passwordEncryptionService;

    @Mock
    private DomibusRawPropertyProvider domibusRawPropertyProvider;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @InjectMocks
    private PasswordEncryptionContextGlobal passwordEncryptionContextGlobal;

    @Test
    public void getProperty() {
        String myProperty = "myProperty";
        passwordEncryptionContextGlobal.getProperty(myProperty);
        verify(domibusRawPropertyProvider).getRawPropertyValue(myProperty);
    }

    @Test
    public void getConfigurationFileName() {
        String myConfFile = "myConfFile";
        when(domibusConfigurationService.getConfigurationFileName()).thenReturn(myConfFile);

        Assertions.assertEquals(myConfFile, passwordEncryptionContextGlobal.getConfigurationFileName());
    }

    @Test
    public void getEncryptedKeyLocation() {
        String encryptionKeyLocation = "home" + File.separator + "location";
        when(passwordEncryptionContextGlobal.getProperty(DOMIBUS_PASSWORD_ENCRYPTION_KEY_LOCATION)).thenReturn(encryptionKeyLocation);

        final String encryptedKeyLocation = passwordEncryptionContextGlobal.getEncryptedKeyLocation();
        assertEquals(encryptionKeyLocation + "/" + PasswordEncryptionContextAbstract.ENCRYPTED_KEY, encryptedKeyLocation);
    }

    @Test
    public void getEncryptedKeyFile() {
        String encryptionKeyLocation = "home" + File.separator + "location";
        when(passwordEncryptionContextGlobal.getProperty(DOMIBUS_PASSWORD_ENCRYPTION_KEY_LOCATION)).thenReturn(encryptionKeyLocation);

        final File encryptedKeyFile = passwordEncryptionContextGlobal.getEncryptedKeyFile();
        assertEquals(PasswordEncryptionContextAbstract.ENCRYPTED_KEY, encryptedKeyFile.getName());
    }
    
}
