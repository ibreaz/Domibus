package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMAIN_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;

/**
 * @author Ion Perpegel
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyProviderImplTest {

    @InjectMocks
    private DomibusPropertyProviderImpl domibusPropertyProvider;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    private ConfigurableEnvironment environment;

    @Mock
    private PropertyProviderDispatcher propertyProviderDispatcher;

    @Mock
    private PrimitivePropertyTypesManager primitivePropertyTypesManager;

    @Mock
    private NestedPropertiesManager nestedPropertiesManager;

    @Mock
    private PropertyProviderHelper propertyProviderHelper;

    @Mock
    private PasswordDecryptionService passwordDecryptionService;

    @Mock
    private AnnotationConfigWebApplicationContext rootContext;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    private PasswordEncryptionService passwordEncryptionService;

    @Mock
    private DomibusPropertyWriteValidator domibusPropertyWriteValidator;

    private final String propertyName = "domibus.property.name";

    private final String propertyValue = "domibus.property.value";

    private final Domain domain = new Domain("domain1", "Domain 1");

    @Test
    public void getPropertyWithDomain(@Mock DomibusPropertyMetadata meta) {

        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(meta);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(propertyName, domain)).thenReturn(propertyValue);

        String result = domibusPropertyProvider.getProperty(domain, propertyName);
        assertEquals(propertyValue, result);
        verify(propertyProviderDispatcher).getInternalOrExternalProperty(propertyName, domain);
    }


    @Test
    public void setPropertyWithCurrentDomain(@Mock DomibusPropertyMetadata meta) {
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(domain);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(meta);
        when(passwordEncryptionService.encryptPropertyIfApplicable(domain, propertyName, propertyValue)).thenReturn(propertyValue);
        domibusPropertyProvider.setProperty(domain, propertyName, propertyValue, true);
        verify(propertyProviderDispatcher).setInternalOrExternalProperty(domain, propertyName, propertyValue, true);
    }

    @Test
    void getDomainProperty_NullDomain() {
        Assertions.assertThrows(DomibusPropertyException.class, () -> domibusPropertyProvider.getProperty(null, propertyName));
        verify(globalPropertyMetadataManager, never()).getPropertyMetadata(propertyName);
    }

    @Test
    public void getIntegerProperty(@Mock DomibusPropertyMetadata propMeta) {
        String val = "2";
        Integer intVal = Integer.valueOf(val);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.POSITIVE_INTEGER);
        when(primitivePropertyTypesManager.getIntegerValue(propertyName, val)).thenReturn(intVal);

        DomibusPropertyProviderImpl spyProvider = spy(domibusPropertyProvider);
        doReturn(val).when(spyProvider).getProperty(propertyName);

        Integer res = spyProvider.getIntegerProperty(propertyName);

        assertEquals(intVal, res);
    }

    @Test
    public void getLongProperty(@Mock DomibusPropertyMetadata propMeta) {
        String val = "2";
        Long longVal = Long.valueOf(val);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.NUMERIC);
        when(primitivePropertyTypesManager.getLongValue(propertyName, val)).thenReturn(longVal);

        DomibusPropertyProviderImpl spyProvider = spy(domibusPropertyProvider);
        doReturn(val).when(spyProvider).getProperty(propertyName);

        Long res = spyProvider.getLongProperty(propertyName);

        assertEquals(longVal, res);
    }

    @Test
    public void getBooleanProperty(@Mock DomibusPropertyMetadata propMeta) {
        String val = "true";
        Boolean boolVal = Boolean.valueOf(val);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.BOOLEAN);
        when(primitivePropertyTypesManager.getBooleanValue(propertyName, val)).thenReturn(boolVal);

        DomibusPropertyProviderImpl spyProvider = spy(domibusPropertyProvider);
        doReturn(val).when(spyProvider).getProperty(propertyName);

        Boolean res = spyProvider.getBooleanProperty(propertyName);

        assertEquals(boolVal, res);
    }

    @Test
    public void getBooleanDomainProperty(@Mock DomibusPropertyMetadata propMeta) {
        String val = "true";
        Boolean boolVal = Boolean.valueOf(val);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.BOOLEAN);
        when(primitivePropertyTypesManager.getBooleanValue(propertyName, val)).thenReturn(boolVal);

        DomibusPropertyProviderImpl spyProvider = spy(domibusPropertyProvider);
        doReturn(val).when(spyProvider).getProperty(domain, propertyName);

        Boolean res = spyProvider.getBooleanProperty(domain, propertyName);

        assertEquals(boolVal, res);
    }

    @Test
    public void getPropertyValue(@Mock DomibusPropertyMetadata meta) {

        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(meta);

        when(propertyProviderDispatcher.getInternalOrExternalProperty(propertyName, domain)).thenReturn(propertyValue);

        when(meta.isEncrypted()).thenReturn(true);

        when(passwordDecryptionService.isValueEncrypted(anyString())).thenReturn(true);

        domibusPropertyProvider.getPropertyValue(propertyName, domain);
        verify(passwordDecryptionService).decryptProperty(domain, propertyName, propertyValue);
    }

    @Test
    public void getCommaSeparatedPropertyValues_throwsExceptionForPropertiesNotHavingTheCommaSeparatedListType(
            @Mock DomibusPropertyMetadata domibusPropertyMetadata) {

        when(domibusPropertyMetadata.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.NUMERIC);

        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(domibusPropertyMetadata);

        // THEN
        DomibusPropertyException exception = Assertions.assertThrows(
                DomibusPropertyException.class,
                () -> {
                    // WHEN
                    domibusPropertyProvider.getCommaSeparatedPropertyValues(propertyName);
                }, "Should have thrown a DomibusPropertyException when retrieving the comma separated property " +
                "values for a property not having a comma separated list type");
        Assertions.assertEquals("Cannot get the individual parts for property " + propertyName + " because its type "
                + DomibusPropertyMetadata.Type.NUMERIC + " is not a comma separated list one",
                exception.getMessage(), "Should have thrown a DomibusPropertyException indicating the property type is " +
                "not a comma separated list type");
    }

    @Test
    public void getCommaSeparatedPropertyValues_returnsEmptyListForPropertyHavingTheCommaSeparatedListTypeWhenItsValueIsNull(
            @Mock DomibusPropertyMetadata domibusPropertyMetadata) {

        when(domibusPropertyMetadata.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST);

        when(domibusPropertyMetadata.isEncrypted()).thenReturn(false);

        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(domibusPropertyMetadata);

        when(propertyProviderDispatcher.getInternalOrExternalProperty(eq(propertyName), any(Domain.class))).thenReturn(null);

        // WHEN
        List<String> result = domibusPropertyProvider.getCommaSeparatedPropertyValues(propertyName);

        // THEN
        Assertions.assertEquals(Collections.emptyList(),
                result, "Should have returned an empty list when getting the comma separated property " +
                "values for a property having a comma separated list type and a null value");
    }

    @Test
    public void getCommaSeparatedPropertyValues_returnsEmptyListForPropertyHavingTheCommaSeparatedListTypeWhenItsValueIsEmpty(
            @Mock DomibusPropertyMetadata domibusPropertyMetadata) {
        final String value = "";
        when(domibusPropertyMetadata.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST);
        when(domibusPropertyMetadata.isEncrypted()).thenReturn(false);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(domibusPropertyMetadata);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(eq(propertyName), any(Domain.class))).thenReturn(value);

        // WHEN
        List<String> result = domibusPropertyProvider.getCommaSeparatedPropertyValues(propertyName);

        // THEN
        Assertions.assertEquals(Collections.emptyList(),
                result, "Should have returned an empty list when getting the comma separated property " +
                "values for a property having a comma separated list type and an empty value");
    }

    @Test
    public void getCommaSeparatedPropertyValues_returnsEmptyListForPropertyHavingTheCommaSeparatedListTypeWhenItsValueIsBlank(
            @Mock DomibusPropertyMetadata domibusPropertyMetadata) {
        final String value = "   ";
        when(domibusPropertyMetadata.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST);
        when(domibusPropertyMetadata.isEncrypted()).thenReturn(false);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(domibusPropertyMetadata);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(eq(propertyName), any(Domain.class))).thenReturn(value);

        // WHEN
        List<String> result = domibusPropertyProvider.getCommaSeparatedPropertyValues(propertyName);

        // THEN
        Assertions.assertEquals(Collections.emptyList(),
                result, "Should have returned an empty list when getting the comma separated property " +
                "values for a property having a comma separated list type and a blank value");
    }

    @Test
    public void getCommaSeparatedPropertyValues_returnsListContainingAllIndividualElementsForPropertyHavingTheCommaSeparatedListTypeWhenItsValueIsValid(
            @Mock DomibusPropertyMetadata domibusPropertyMetadata) {
        final String value = "value1,value2,value3,,value4, value5 ,";
        when(domibusPropertyMetadata.getTypeAsEnum()).thenReturn(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST);
        when(domibusPropertyMetadata.isEncrypted()).thenReturn(false);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(domibusPropertyMetadata);
        // a current domain is required: any(Domain.class) does not match the null domain
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(domain);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(eq(propertyName), any(Domain.class))).thenReturn(value);

        // WHEN
        List<String> result = domibusPropertyProvider.getCommaSeparatedPropertyValues(propertyName);

        // THEN
        Assertions.assertEquals(Arrays.asList("value1", "value2", "value3", "value4", "value5"),
                result, "Should have returned a list containing all the individual elements when getting " +
                "the comma separated property values for a property having a comma separated list type and a valid value");
    }

    @Test
    public void getDomainTitle(@Mock Domain domain) {
        String domainTitle = StringUtils.repeat("X", 52);
        DomibusPropertyProviderImpl spyProvider = spy(domibusPropertyProvider);
        doReturn(domainTitle).when(spyProvider).getProperty(domain, DOMAIN_TITLE);

        String newDomainTitle = spyProvider.getDomainTitle(domain);

        Assertions.assertEquals(50, newDomainTitle.length());
    }

    @Test
    void loadProperties_readsThroughConfigurationProviderSpiSoCustomProvidersAreSupported(
            @Mock DomibusPropertyMetadata titleMeta) throws Exception {
        // GIVEN a domain properties file that is only reachable through the configuration provider (eg S3),
        // not on the local file system where the Domibus config location temporary directory points to
        String propertiesFilePath = "domains/domain1/domain1-domibus.properties";
        String fileContent = propertyName + "=" + propertyValue;

        MutablePropertySources propertySources = new MutablePropertySources();
        propertySources.addLast(new MapPropertySource(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Collections.emptyMap()));
        when(environment.getPropertySources()).thenReturn(propertySources);

        DomibusConfigurationManagerSpi configurationProvider = mock(DomibusConfigurationManagerSpi.class);
        DomibusResource domibusResource = new DomibusResource("domain1-domibus.properties", propertiesFilePath,
                propertiesFilePath, null, new ByteArrayInputStream(fileContent.getBytes(StandardCharsets.UTF_8)), null);
        when(configurationProvider.getResource(propertiesFilePath, propertiesFilePath)).thenReturn(domibusResource);

        // stubs needed by the domain title refresh performed at the end of loadProperties
        when(globalPropertyMetadataManager.getPropertyMetadata(DOMAIN_TITLE)).thenReturn(titleMeta);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(DOMAIN_TITLE, domain)).thenReturn("Domain 1 title");

        // WHEN
        try (MockedStatic<DomibusConfigurationManagerSpiProvider> mockedProvider =
                     Mockito.mockStatic(DomibusConfigurationManagerSpiProvider.class)) {
            mockedProvider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider)
                    .thenReturn(configurationProvider);

            domibusPropertyProvider.loadProperties(domain, propertiesFilePath);
        }

        // THEN the properties are read through the SPI and NOT directly from the local config location on disk
        verify(configurationProvider).getResource(propertiesFilePath, propertiesFilePath);
        verify(domibusConfigurationService, never()).getConfigLocation();

        DomibusPropertiesPropertySource addedSource =
                (DomibusPropertiesPropertySource) propertySources.get("domain1-domibus.properties");
        Assertions.assertNotNull(addedSource, "The domain properties should have been loaded as a new property source");
        assertEquals(propertyValue, addedSource.getProperty(propertyName));
    }
}
