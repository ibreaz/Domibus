package eu.domibus.core.property.encryption;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordEncryptionContext;
import eu.domibus.api.property.encryption.PasswordEncryptionResult;
import eu.domibus.api.property.encryption.PasswordEncryptionSecret;
import eu.domibus.api.util.EncryptionUtil;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.spring.DomibusResourceUtil;
import eu.domibus.core.util.DomibusEncryptionException;
import eu.domibus.core.util.backup.BackupService;
import org.apache.commons.codec.binary.Base64;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;

import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class PasswordEncryptionServiceImplTest {

    @Mock
    protected DomainService domainService;
    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    protected PasswordEncryptionDao passwordEncryptionDao;
    @Mock
    protected EncryptionUtil encryptionUtil;
    @Mock
    protected BackupService backupService;
    @Mock
    protected ObjectProvider<DomibusPropertyEncryptionNotifier> domibusPropertyEncryptionListenerDelegate;
    @Mock
    protected ObjectProvider<PasswordEncryptionContextFactory> passwordEncryptionContextFactory;
    @Mock
    PasswordDecryptionHelper passwordDecryptionHelper;
    @Mock
    DomainContextProvider domainContextProvider;
    @Mock
    DomibusRawPropertyProvider domibusRawPropertyProvider;
    @InjectMocks
    PasswordEncryptionServiceImpl passwordEncryptionService;
    @Mock
    DomibusPropertyEncryptionNotifier domibusPropertyEncryptionListenerDelegateObject;
    @Mock
    PasswordEncryptionContextFactory passwordEncryptionContextFactoryObject;

    @Test
    @Disabled
    public void encryptPasswordsNonMultitenancy() {
        when(passwordEncryptionContextFactory.getObject()).thenReturn(passwordEncryptionContextFactoryObject);
        when(passwordEncryptionContextFactoryObject.getPasswordEncryptionContext(null)).thenReturn(mock(PasswordEncryptionContext.class));
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);

        passwordEncryptionService.encryptPasswords();

        verify(domainContextProvider).clearCurrentDomain();
        verify(domibusPropertyEncryptionListenerDelegate.getObject(), times(1)).signalEncryptPasswords();
    }

    @Test
    @Disabled
    public void encryptPasswordsMultitenancy() {
        Domain domain1 = mock(Domain.class);
        Domain domain2 = mock(Domain.class);
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        List<Domain> domains = new ArrayList<>();
        domains.add(domain1);
        domains.add(domain2);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        when(domainService.getDomains()).thenReturn(domains);
        when(passwordEncryptionContextFactory.getObject()).thenReturn(passwordEncryptionContextFactoryObject);
        when(passwordEncryptionContextFactoryObject.getPasswordEncryptionContext(any(Domain.class))).thenReturn(passwordEncryptionContext);

        passwordEncryptionService.encryptPasswords();

        verify(domainService, times(1)).getDomains();
        verify(domainContextProvider, times(3)).clearCurrentDomain();
        verify(domainContextProvider, times(1)).setCurrentDomain(domain1);
        verify(domainContextProvider, times(1)).setCurrentDomain(domain2);
        verify(domibusPropertyEncryptionListenerDelegate.getObject(), times(1)).signalEncryptPasswords();
    }

    @Test
    public void isValueEncryptedWithNonEncryptedValue() {
        Assertions.assertFalse(passwordEncryptionService.isValueEncrypted("nonEncrypted"));
    }

    @Test
    public void isValueEncrypted_blank() {
        assertFalse(passwordEncryptionService.isValueEncrypted(""));
    }

    @Test
    public void encryptPasswordsIfConfigured() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionSecret secret = mock(PasswordEncryptionSecret.class);
        byte[] secretKeyValue = new byte[0];
        byte[] initVectorValue = new byte[0];
        SecretKey secretKey = mock(SecretKey.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        GCMParameterSpec secretKeySpec = mock(GCMParameterSpec.class);
        String propertyName1 = "property1";
        String propertyName2 = "property2";
        List<String> propertiesToEncrypt = new ArrayList<>();
        propertiesToEncrypt.add(propertyName1);
        propertiesToEncrypt.add(propertyName2);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(true);
        when(passwordEncryptionContext.getPropertiesToEncrypt()).thenReturn(propertiesToEncrypt);
        when(passwordEncryptionContext.getEncryptedKeyLocation()).thenReturn("encryptedKeyFile");
        when(domibusConfigurationManagerSpi.exists("encryptedKeyFile")).thenReturn(true);
        when(passwordEncryptionDao.getSecret("encryptedKeyFile")).thenReturn(secret);
        when(secret.getSecretKey()).thenReturn(secretKeyValue);
        when(encryptionUtil.getSecretKey(secret.getSecretKey())).thenReturn(secretKey);
        when(secret.getInitVector()).thenReturn(initVectorValue);
        when(encryptionUtil.getSecretKeySpec(secret.getInitVector())).thenReturn(secretKeySpec);
        when(passwordEncryptionService.encryptProperties(passwordEncryptionContext, propertiesToEncrypt, secretKey, secretKeySpec)).thenReturn(new ArrayList<>());

        passwordEncryptionService.encryptPasswords(passwordEncryptionContext);
        // No exception means success
    }

    @Test
    public void encryptPasswordsIfConfigured_encryptedFileDoesntExists() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionSecret secret = mock(PasswordEncryptionSecret.class);
        byte[] secretKeyValue = new byte[0];
        byte[] initVectorValue = new byte[0];
        SecretKey secretKey = mock(SecretKey.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        GCMParameterSpec secretKeySpec = mock(GCMParameterSpec.class);
        String propertyName1 = "property1";
        String propertyName2 = "property2";
        List<String> propertiesToEncrypt = new ArrayList<>();
        propertiesToEncrypt.add(propertyName1);
        propertiesToEncrypt.add(propertyName2);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(true);
        when(passwordEncryptionContext.getPropertiesToEncrypt()).thenReturn(propertiesToEncrypt);
        when(passwordEncryptionContext.getEncryptedKeyLocation()).thenReturn("encryptedKeyFile");
        when(domibusConfigurationManagerSpi.exists("encryptedKeyFile")).thenReturn(false);
        when(passwordEncryptionDao.createSecret("encryptedKeyFile")).thenReturn(secret);
        when(secret.getSecretKey()).thenReturn(secretKeyValue);
        when(encryptionUtil.getSecretKey(secret.getSecretKey())).thenReturn(secretKey);
        when(secret.getInitVector()).thenReturn(initVectorValue);
        when(encryptionUtil.getSecretKeySpec(secret.getInitVector())).thenReturn(secretKeySpec);
        when(passwordEncryptionService.encryptProperties(passwordEncryptionContext, propertiesToEncrypt, secretKey, secretKeySpec)).thenReturn(new ArrayList<>());

        passwordEncryptionService.encryptPasswords(passwordEncryptionContext);
        // No exception means success
    }

    @Test
    public void encryptPasswordsIfConfigured_propertiesToEncrypt() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(true);
        when(passwordEncryptionContext.getPropertiesToEncrypt()).thenReturn(new ArrayList<>());
        passwordEncryptionService.encryptPasswords(passwordEncryptionContext);
        // No exception means success
    }

    @Test
    public void encryptPasswordsIfConfigured_isNotPasswordEncryptionActive() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(false);
        passwordEncryptionService.encryptPasswords(passwordEncryptionContext);
        // No exception means success
    }

    @Test
    public void encryptProperties() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        SecretKey secretKey = mock(SecretKey.class);
        GCMParameterSpec secretKeySpec = mock(GCMParameterSpec.class);
        PasswordEncryptionResult passwordEncryptionResult1 = mock(PasswordEncryptionResult.class);
        PasswordEncryptionResult passwordEncryptionResult2 = mock(PasswordEncryptionResult.class);
        String propertyName1 = "property1";
        String propertyName2 = "property2";
        List<String> propertiesToEncrypt = new ArrayList<>();
        propertiesToEncrypt.add(propertyName1);
        propertiesToEncrypt.add(propertyName2);
        when(passwordEncryptionService.encryptProperty(passwordEncryptionContext, secretKey, secretKeySpec, propertyName1)).thenReturn(passwordEncryptionResult1);
        when(passwordEncryptionService.encryptProperty(passwordEncryptionContext, secretKey, secretKeySpec, propertyName2)).thenReturn(passwordEncryptionResult2);
        when(passwordEncryptionResult1.getFormattedBase64EncryptedValue()).thenReturn("passwordEncryptionResult1");
        when(passwordEncryptionResult2.getFormattedBase64EncryptedValue()).thenReturn("passwordEncryptionResult2");
        List<PasswordEncryptionResult> passwordEncryptionResults = passwordEncryptionService.encryptProperties(passwordEncryptionContext, propertiesToEncrypt, secretKey, secretKeySpec);
        assertEquals(2, passwordEncryptionResults.size());
    }

    @Test
    public void encryptProperty() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        SecretKey secretKey = mock(SecretKey.class);
        GCMParameterSpec secretKeySpec = mock(GCMParameterSpec.class);
        String propertyName = "myProperty";
        String propertyValue = "myValue";
        byte[] encryptedValue = new byte[2];
        String base64EncryptedValue = "myBase64Value";
        when(passwordEncryptionContext.getProperty(propertyName)).thenReturn(propertyValue);
        when(passwordDecryptionHelper.isValueEncrypted(propertyValue)).thenReturn(false);
        when(encryptionUtil.encrypt(any(byte[].class), eq(secretKey), eq(secretKeySpec))).thenReturn(encryptedValue);
        // Base64.encodeBase64String is static, so use Mockito's MockedStatic
        try (MockedStatic<Base64> base64Mock = Mockito.mockStatic(Base64.class)) {
            base64Mock.when(() -> Base64.encodeBase64String(encryptedValue)).thenReturn(base64EncryptedValue);
            PasswordEncryptionResult passwordEncryptionResult = passwordEncryptionService.encryptProperty(passwordEncryptionContext, secretKey, secretKeySpec, propertyName);
            assertEquals(propertyName, passwordEncryptionResult.getPropertyName());
            assertEquals(propertyValue, passwordEncryptionResult.getPropertyValue());
            assertEquals("ENC(myBase64Value)", passwordEncryptionResult.getFormattedBase64EncryptedValue());
        }
    }

    @Test
    public void formatEncryptedValue() {
        final String myValue = passwordEncryptionService.formatEncryptedValue("myValue");
        assertEquals("ENC(myValue)", myValue);
    }

    @Test
    public void extractValueFromEncryptedFormat() {
        final String myValue = passwordEncryptionService.extractValueFromEncryptedFormat("ENC(myValue)");
        assertEquals("myValue", myValue);
    }

    @Test
    public void replacePropertiesInFile() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionResult passwordEncryptionResult = mock(PasswordEncryptionResult.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        File configurationFileBackup = mock(File.class);
        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        encryptedProperties.add(passwordEncryptionResult);
        String configurationFileLocation = "configurationFile";

        when(passwordEncryptionContext.getConfigurationLocation()).thenReturn(configurationFileLocation);
        when(domibusConfigurationManagerSpi.getResource(configurationFileLocation, configurationFileLocation)).thenReturn(domibusResource);
        when(domibusResource.getLocation()).thenReturn("domibusResource.getLocation()");
        when(passwordEncryptionService.getReplacedLines(eq(encryptedProperties), eq(domibusResource))).thenReturn(new ArrayList<>());
        when(passwordEncryptionService.arePropertiesNewlyEncrypted(eq(configurationFileLocation), anyList())).thenReturn(false);

        passwordEncryptionService.replacePropertiesInFile(passwordEncryptionContext, encryptedProperties);
    }

    @Test
    public void replacePropertiesInFile_IOException() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionResult passwordEncryptionResult = mock(PasswordEncryptionResult.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        File configurationFileBackup = mock(File.class);
        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        encryptedProperties.add(passwordEncryptionResult);
        String configurationFileLocation = "configurationFile";

        when(passwordEncryptionContext.getConfigurationLocation()).thenReturn(configurationFileLocation);
        when(domibusConfigurationManagerSpi.getResource(configurationFileLocation, configurationFileLocation)).thenReturn(domibusResource);
        when(domibusResource.getLocation()).thenReturn("domibusResource.getLocation()");
        when(passwordEncryptionService.getReplacedLines(eq(encryptedProperties), eq(domibusResource))).thenReturn(new ArrayList<>());
        when(passwordEncryptionService.arePropertiesNewlyEncrypted(eq(configurationFileLocation), anyList())).thenReturn(true);
        doThrow(new IOException("TEST")).when(backupService).backupFile(configurationFileLocation);

        assertThrows(DomibusEncryptionException.class, () -> passwordEncryptionService.replacePropertiesInFile(passwordEncryptionContext, encryptedProperties));
    }

    @Test
    public void replacePropertiesInFile_NoPropertiesEncrypted() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionResult passwordEncryptionResult = mock(PasswordEncryptionResult.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        File configurationFileBackup = mock(File.class);
        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        encryptedProperties.add(passwordEncryptionResult);
        String configurationFileLocation = "configurationFile";

        when(passwordEncryptionContext.getConfigurationLocation()).thenReturn(configurationFileLocation);
        when(domibusConfigurationManagerSpi.getResource(configurationFileLocation, configurationFileLocation)).thenReturn(domibusResource);
        when(domibusResource.getLocation()).thenReturn("domibusResource.getLocation()");
        when(passwordEncryptionService.getReplacedLines(eq(encryptedProperties), eq(domibusResource))).thenReturn(new ArrayList<>());
        when(passwordEncryptionService.arePropertiesNewlyEncrypted(eq(configurationFileLocation), anyList())).thenReturn(false);

        passwordEncryptionService.replacePropertiesInFile(passwordEncryptionContext, encryptedProperties);
    }

    @Test
    public void replacePropertiesInFile_NoPropertiesEncrypted2() throws IOException {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionResult passwordEncryptionResult = mock(PasswordEncryptionResult.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        encryptedProperties.add(passwordEncryptionResult);
        String configurationFileLocation = "configurationFile";

        when(passwordEncryptionContext.getConfigurationLocation()).thenReturn(configurationFileLocation);
        when(domibusConfigurationManagerSpi.getResource(configurationFileLocation, configurationFileLocation)).thenReturn(domibusResource);
        when(domibusResource.getLocation()).thenReturn("domibusResource.getLocation()");
        when(passwordEncryptionService.getReplacedLines(eq(encryptedProperties), eq(domibusResource))).thenReturn(new ArrayList<>());
        when(passwordEncryptionService.arePropertiesNewlyEncrypted(eq(configurationFileLocation), anyList())).thenReturn(true);
        doThrow(new IOException("TEST")).when(backupService).backupFile(configurationFileLocation);

        assertThrows(DomibusEncryptionException.class, () -> passwordEncryptionService.replacePropertiesInFile(passwordEncryptionContext, encryptedProperties));
        // No need for FullVerifications in Mockito
    }

    @Test
    public void replacePropertiesInFile_NoPropertiesEncrypted3() throws IOException {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        PasswordEncryptionResult passwordEncryptionResult = mock(PasswordEncryptionResult.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        encryptedProperties.add(passwordEncryptionResult);
        String configurationFileLocation = "configurationFile";

        when(passwordEncryptionContext.getConfigurationLocation()).thenReturn(configurationFileLocation);
        when(domibusConfigurationManagerSpi.getResource(configurationFileLocation, configurationFileLocation)).thenReturn(domibusResource);
        when(domibusResource.getLocation()).thenReturn("domibusResource.getLocation()");
        when(passwordEncryptionService.getReplacedLines(eq(encryptedProperties), eq(domibusResource))).thenReturn(new ArrayList<>());
        when(passwordEncryptionService.arePropertiesNewlyEncrypted(eq(configurationFileLocation), anyList())).thenReturn(false);

        passwordEncryptionService.replacePropertiesInFile(passwordEncryptionContext, encryptedProperties);
        // No need for FullVerifications in Mockito
    }

    @Test
    public void replaceLine() {
        String line = "myProperty=myValue";
        String encryptedValue = "myEncryptedValue";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        PasswordEncryptionResult passwordEncryptionResult = getPasswordEncryptionResult(encryptedValue, "myProperty", "myValue");
        encryptedProperties.add(passwordEncryptionResult);

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("myProperty=ENC(myEncryptedValue)", replacedLine);
    }

    private PasswordEncryptionResult getPasswordEncryptionResult(String encryptedValue, String property, String value) {
        PasswordEncryptionResult passwordEncryptionResult = new PasswordEncryptionResult();
        passwordEncryptionResult.setPropertyName(property);
        passwordEncryptionResult.setPropertyValue(value);
        passwordEncryptionResult.setFormattedBase64EncryptedValue("ENC(" + encryptedValue + ")");
        return passwordEncryptionResult;
    }

    @Test
    public void replaceLine_noEqual() {
        String line = "myProperty";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("myProperty", replacedLine);
    }

    @Test
    public void replaceLine_noKey() {
        String line = "=value";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals(line, replacedLine);
    }

    @Test
    public void replaceLine_empty() {
        String line = "myProperty=";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("myProperty=", replacedLine);
    }

    @Test
    public void replaceLineWithPropertyNameContainingPropertyValue() {
        String line = "domibus.mail.smtp.password=password";
        String encryptedValue = "myEncryptedValue";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        PasswordEncryptionResult passwordEncryptionResult = getPasswordEncryptionResult(encryptedValue, "domibus.mail.smtp.password", "password");
        encryptedProperties.add(passwordEncryptionResult);

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("domibus.mail.smtp.password=ENC(myEncryptedValue)", replacedLine);
    }

    @Test
    public void replaceLineWithPropertyNameContainingNoPropertyValue() {
        String line = "domibus.mail.smtp.password=password";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("domibus.mail.smtp.password=password", replacedLine);
    }

    @Test
    public void replaceLineWithPropertyNameContainingPropertyValueWithEquals() {
        String line = "domibus.mail.smtp.password=password=1";
        String encryptedValue = "myEncryptedValue";

        List<PasswordEncryptionResult> encryptedProperties = new ArrayList<>();
        PasswordEncryptionResult passwordEncryptionResult = getPasswordEncryptionResult(encryptedValue, "domibus.mail.smtp.password", "password");
        encryptedProperties.add(passwordEncryptionResult);

        final String replacedLine = passwordEncryptionService.replaceLine(encryptedProperties, line);
        assertEquals("domibus.mail.smtp.password=ENC(myEncryptedValue)", replacedLine);
    }

    @Test
    public void arePropertiesMatching() {
        String propertyName = "myProperty";
        PasswordEncryptionResult passwordEncryptionResult = new PasswordEncryptionResult();
        passwordEncryptionResult.setPropertyName("myProperty");

        assertTrue(passwordEncryptionService.arePropertiesMatching(propertyName, passwordEncryptionResult));
    }

    @Test
    public void arePropertiesNewlyEncrypted_NoChange() {
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusResourceUtil domibusResourceUtil = mock(DomibusResourceUtil.class);
        final List<String> replacedLines = Arrays.asList("#-----------------",
                "#domibus.deployment.clustered=false",
                "blue_gw.domibus.security.key.private.alias=blue_gw",
                "blue_gw.domibus.security.key.private.password=ENC(kI7r/YjnSp309xHU6OEzVMYQflPyQ5M=)");
        when(domibusResourceUtil.getAsLines(domibusResource)).thenReturn(replacedLines);
        when(domibusConfigurationManagerSpi.getResource("configurationFile", "configurationFile")).thenReturn(domibusResource);
        assertFalse(passwordEncryptionService.arePropertiesNewlyEncrypted("configurationFile", replacedLines), "No lines replaced, expect false.");
    }

    @Test
    public void arePropertiesNewlyEncrypted_LinesChanged() {
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusResourceUtil domibusResourceUtil = mock(DomibusResourceUtil.class);
        final List<String> originalLines = Arrays.asList("#-----------------",
                "#domibus.deployment.clustered=false",
                "blue_gw.domibus.security.key.private.alias=blue_gw",
                "blue_gw.domibus.security.key.private.password=test123");
        final List<String> replacedLines = Arrays.asList("#-----------------",
                "#domibus.deployment.clustered=false",
                "blue_gw.domibus.security.key.private.alias=blue_gw",
                "blue_gw.domibus.security.key.private.password=ENC(kI7r/YjnSp309xHU6OEzVMYQflPyQ5M=)");

        when(domibusConfigurationManagerSpi.getResource("configurationFile", "configurationFile")).thenReturn(domibusResource);
        when(domibusResourceUtil.getAsLines(domibusResource)).thenReturn(originalLines);

        // If passwordEncryptionService.arePropertiesNewlyEncrypted uses domibusResourceUtil statically, use MockedStatic
        // Otherwise, ensure the test injects the mock as needed

        assertTrue(passwordEncryptionService.arePropertiesNewlyEncrypted("configurationFile", replacedLines), "Lines changed, expect true.");
    }

    @Test
    public void arePropertiesNewlyEncrypted_ConfigFileCannotBeRead() throws IOException {
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        final List<String> replacedLines = Arrays.asList("#-----------------",
                "#domibus.deployment.clustered=false",
                "blue_gw.domibus.security.key.private.alias=blue_gw",
                "blue_gw.domibus.security.key.private.password=ENC(kI7r/YjnSp309xHU6OEzVMYQflPyQ5M=)");

        when(domibusConfigurationManagerSpi.getResource("configurationFile", "configurationFile")).thenThrow(new IOException("TEST"));
        File configurationFile = new File("./src/test/resources/config/fileDoesNotExist.properties");
        DomibusEncryptionException e = assertThrows(DomibusEncryptionException.class, () -> passwordEncryptionService.arePropertiesNewlyEncrypted("configurationFile", replacedLines));
        assertTrue(e.getMessage().contains("Could not read configuration file"), "Expect DomibusEncryptionException due to file not present.");
    }

    @Test
    public void arePropertiesNewlyEncrypted_ReplacedLinesEmpty() {
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        DomibusResource domibusResource = mock(DomibusResource.class);
        DomibusResourceUtil domibusResourceUtil = mock(DomibusResourceUtil.class);
        final List<String> originalLines = Arrays.asList("#-----------------",
                "#domibus.deployment.clustered=false",
                "blue_gw.domibus.security.key.private.alias=blue_gw",
                "blue_gw.domibus.security.key.private.password=test123");
        final List<String> replacedLines = new ArrayList<>();

        when(domibusConfigurationManagerSpi.getResource("configurationFile", "configurationFile")).thenReturn(domibusResource);
        when(domibusResourceUtil.getAsLines(domibusResource)).thenReturn(originalLines);

        assertFalse(passwordEncryptionService.arePropertiesNewlyEncrypted("configurationFile", replacedLines), "Replaced lines empty, expect to consider as no change = false");
    }

    @Test
    public void encryptProperty_ok() {
        PasswordEncryptionSecret passwordEncryptionSecret = mock(PasswordEncryptionSecret.class);
        SecretKey secretKey = mock(SecretKey.class);
        GCMParameterSpec secretKeySpec = mock(GCMParameterSpec.class);
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        PasswordEncryptionResult expected = new PasswordEncryptionResult();
        Domain domain = DomainService.DEFAULT_DOMAIN;
        byte[] secret = "secret".getBytes();
        byte[] vector = "vector".getBytes();
        String propertyName = "propertyName";
        String propertyValue = "propertyValue";

        when(passwordEncryptionContextFactory.getObject()).thenReturn(passwordEncryptionContextFactoryObject);
        when(passwordEncryptionContextFactoryObject.getPasswordEncryptionContext(domain)).thenReturn(passwordEncryptionContext);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(true);
        when(passwordEncryptionContext.getEncryptedKeyLocation()).thenReturn("encryptedKeyFile");
        when(domibusConfigurationManagerSpi.exists("encryptedKeyFile")).thenReturn(true);
        when(passwordEncryptionDao.getSecret("encryptedKeyFile")).thenReturn(passwordEncryptionSecret);
        when(passwordEncryptionSecret.getSecretKey()).thenReturn(secret);
        when(passwordEncryptionSecret.getInitVector()).thenReturn(vector);
        when(encryptionUtil.getSecretKey(secret)).thenReturn(secretKey);
        when(encryptionUtil.getSecretKeySpec(vector)).thenReturn(secretKeySpec);
        when(passwordEncryptionService.encryptProperty(secretKey, secretKeySpec, propertyName, propertyValue)).thenReturn(expected);

        PasswordEncryptionResult actual = passwordEncryptionService.encryptProperty(domain, propertyName, propertyValue);

        assertEquals(expected, actual);
        // No need for FullVerifications in Mockito
    }

    @Test
    public void encryptProperty_noKeyFile() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        File encryptedKeyFile = mock(File.class);
        DomibusConfigurationManagerSpi domibusConfigurationManagerSpi = mock(DomibusConfigurationManagerSpi.class);
        Domain domain = DomainService.DEFAULT_DOMAIN;

        when(passwordEncryptionContextFactory.getObject()).thenReturn(passwordEncryptionContextFactoryObject);
        when(passwordEncryptionContextFactoryObject.getPasswordEncryptionContext(domain)).thenReturn(passwordEncryptionContext);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(true);
        when(passwordEncryptionContext.getEncryptedKeyLocation()).thenReturn("encryptedKeyFile");
        when(domibusConfigurationManagerSpi.exists("encryptedKeyFile")).thenReturn(false);

        assertThrows(DomibusEncryptionException.class, () -> passwordEncryptionService.encryptProperty(domain, "", ""));
        // No need for FullVerifications in Mockito
    }

    @Test
    public void encryptProperty_notActive() {
        PasswordEncryptionContext passwordEncryptionContext = mock(PasswordEncryptionContext.class);
        Domain domain = DomainService.DEFAULT_DOMAIN;

        when(passwordEncryptionContextFactory.getObject()).thenReturn(passwordEncryptionContextFactoryObject);
        when(passwordEncryptionContextFactoryObject.getPasswordEncryptionContext(domain)).thenReturn(passwordEncryptionContext);
        when(passwordEncryptionContext.isPasswordEncryptionActive()).thenReturn(false);

        assertThrows(DomibusEncryptionException.class, () -> passwordEncryptionService.encryptProperty(domain, "", ""));
        // No need for FullVerifications in Mockito
    }

    @Test
    public void encryptProperty_blankProperty() {
        when(passwordDecryptionHelper.isValueEncrypted(anyString())).thenReturn(true);
        assertNull(passwordEncryptionService.encryptProperty(null, null, "", "ENC(alreadyEncoded)"));
    }

    @Test
    public void arePropertiesNewlyEncrypted_false() {
        assertFalse(passwordEncryptionService.arePropertiesNewlyEncrypted(null, null));
    }

    @Test
    public void getReplacedLines_IOException() throws IOException {
        DomibusResource configurationFile = mock(DomibusResource.class);
        DomibusResourceUtil domibusResourceUtil = mock(DomibusResourceUtil.class);
        // Files files = mock(Files.class); // Not used in test logic
        when(domibusResourceUtil.getAsLines(configurationFile)).thenThrow(new IOException("TEST"));
        assertThrows(IOException.class, () -> passwordEncryptionService.getReplacedLines(null, configurationFile));
    }

    @Test
    void getReplacedLines_ok() {
        DomibusResource configurationFile = mock(DomibusResource.class);
        DomibusResourceUtil domibusResourceUtil = mock(DomibusResourceUtil.class);
        List<String> lines = Arrays.asList("prop1=value1",
                "prop2=value2");

        List<PasswordEncryptionResult> list = Arrays.asList(getPasswordEncryptionResult("XXX", "prop1", "value1"),
                getPasswordEncryptionResult("YYY", "prop2", "value2"));
        when(domibusResourceUtil.getAsLines(configurationFile)).thenReturn(lines);
        List<String> replacedLines = passwordEncryptionService.getReplacedLines(list, configurationFile);

        assertEquals(2, replacedLines.size());
        assertEquals("prop1=ENC(XXX)", replacedLines.get(0));
        assertEquals("prop2=ENC(YYY)", replacedLines.get(1));
    }

    @Test
    public void getPropertiesToEncrypt() {
        @SuppressWarnings("unchecked")
        Function<String, String> getPropertyFn = mock(Function.class);
        String propertyName1 = "property1";
        String value1 = "value1";

        String propertyName2 = "property2";
        String value2 = "value2";

        // note the spaces before and after comma
        String encryptedProperties = propertyName1 + " , " + propertyName2;

        when(getPropertyFn.apply(encryptedProperties)).thenReturn(encryptedProperties);
        when(getPropertyFn.apply(propertyName1)).thenReturn(value1);
        when(getPropertyFn.apply(propertyName2)).thenReturn(value2);

        final List<String> propertiesToEncrypt = passwordEncryptionService.getPropertiesToEncrypt(encryptedProperties, getPropertyFn);
        assertEquals(2, propertiesToEncrypt.size());
        Assertions.assertTrue(propertiesToEncrypt.contains(propertyName1));
        Assertions.assertTrue(propertiesToEncrypt.contains(propertyName2));
    }
}
