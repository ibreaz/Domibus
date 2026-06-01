package eu.domibus.core.property.encryption;

import eu.domibus.api.multitenancy.Domain;
// ...existing imports...
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
// ...existing imports...
import eu.domibus.api.property.encryption.PasswordEncryptionSecret;
import eu.domibus.api.util.EncryptionUtil;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
// ...existing imports...
// ...existing imports...
import org.junit.jupiter.api.Disabled;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.codec.binary.Base64;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
// ...existing imports...

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */

@ExtendWith(MockitoExtension.class)
public class PasswordDecryptionServiceImplTest {

    @Mock
    protected DomainService domainService;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected PasswordEncryptionDao passwordEncryptionDao;

    @Mock
    protected EncryptionUtil encryptionUtil;

    // @Mock
    // protected BackupService backupService; // Not used in tests

    @Mock
    PasswordDecryptionContextImpl passwordDecryptionContext;

    // @Mock
    // DomainContextProvider domainContextProvider; // Not used in tests

    @Mock
    PasswordDecryptionHelper passwordDecryptionHelper;

    @InjectMocks
    PasswordDecryptionServiceImpl passwordDecryptorService;

    @Test
    public void isValueEncryptedWithNonEncryptedValue() {
        Mockito.when(passwordDecryptionHelper.isValueEncrypted("nonEncrypted")).thenReturn(false);
        Assertions.assertFalse(passwordDecryptorService.isValueEncrypted("nonEncrypted"));
    }

    @Test
    public void isValueEncrypted_blank() {
        Mockito.when(passwordDecryptionHelper.isValueEncrypted("")).thenReturn(false);
        assertFalse(passwordDecryptorService.isValueEncrypted(""));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void decryptProperty() {
        String propertyName = "myProperty";
        String encryptedFormatValue = PasswordEncryptionServiceImpl.ENC_START + "myValue" + PasswordEncryptionServiceImpl.ENC_END;
        Domain domain = Mockito.mock(Domain.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = Mockito.mock(DomibusConfigurationManagerSpi.class);

        Mockito.when(passwordDecryptionContext.getEncryptedKeyLocation(domain)).thenReturn("encryptedKeyFile");
        try (var mocked = Mockito.mockStatic(DomibusConfigurationManagerSpiProvider.class)) {
            mocked.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(domibusConfigurationManagerSpi);
            Mockito.doReturn("result").when(passwordDecryptorService).decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);
            passwordDecryptorService.decryptProperty(domain, propertyName, encryptedFormatValue);
            Mockito.verify(passwordDecryptorService, Mockito.times(1)).decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);
        }
        Mockito.when(domibusConfigurationManagerSpi.exists("encryptedKeyFile")).thenReturn(true);
        Mockito.doReturn("result").when(passwordDecryptorService).decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);

        passwordDecryptorService.decryptProperty(domain, propertyName, encryptedFormatValue);
        Mockito.verify(passwordDecryptorService, Mockito.times(1)).decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void decryptProperty1() {
        String propertyName = "myProperty";
        String encryptedFormatValue = PasswordEncryptionServiceImpl.ENC_START + "myValue" + PasswordEncryptionServiceImpl.ENC_END;
        byte[] encryptedValue = new byte[2];
        PasswordEncryptionSecret secret = Mockito.mock(PasswordEncryptionSecret.class);
        SecretKey secretKey = Mockito.mock(SecretKey.class);
        GCMParameterSpec secretKeySpec = Mockito.mock(GCMParameterSpec.class);

        Mockito.when(passwordDecryptionHelper.isValueEncrypted(encryptedFormatValue)).thenReturn(true);
        Mockito.when(passwordEncryptionDao.getSecret("encryptedKeyFile")).thenReturn(secret);
        Mockito.when(secret.getSecretKey()).thenReturn(new byte[0]);
        Mockito.when(secret.getInitVector()).thenReturn(new byte[0]);
        Mockito.when(encryptionUtil.getSecretKey(Mockito.any(byte[].class))).thenReturn(secretKey);
        Mockito.when(encryptionUtil.getSecretKeySpec(Mockito.any(byte[].class))).thenReturn(secretKeySpec);
        Mockito.doReturn("base64Value").when(passwordDecryptorService).extractValueFromEncryptedFormat(encryptedFormatValue);
        try (var mocked = Mockito.mockStatic(Base64.class)) {
            mocked.when(() -> Base64.decodeBase64("base64Value")).thenReturn(encryptedValue);
            Mockito.when(encryptionUtil.decrypt(encryptedValue, secretKey, secretKeySpec)).thenReturn("result");
            String actual = passwordDecryptorService.decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);
            assertEquals("result", actual);
        }
    }

    @Test
    public void decryptProperty_notEncrypted() {
        String propertyName = "myProperty";
        String encryptedFormatValue = PasswordEncryptionServiceImpl.ENC_START + "myValue" + PasswordEncryptionServiceImpl.ENC_END;
        Mockito.when(passwordDecryptionHelper.isValueEncrypted(encryptedFormatValue)).thenReturn(false);
        String actual = passwordDecryptorService.decryptProperty("encryptedKeyFile", propertyName, encryptedFormatValue);
        assertEquals(encryptedFormatValue, actual);
    }

    @Test
    public void extractValueFromEncryptedFormat() {
        final String myValue = passwordDecryptorService.extractValueFromEncryptedFormat("ENC(myValue)");
        assertEquals("myValue", myValue);
    }

}
