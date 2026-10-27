package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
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
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMAIN_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;

@ExtendWith(MockitoExtension.class)
class DomibusPropertyManagerImplTest {

    @InjectMocks
    private DomibusPropertyManagerImpl domibusPropertyManager;

    @Mock
    private PropertyProviderDispatcher propertyProviderDispatcher;

    @Mock
    private PrimitivePropertyTypesManager primitivePropertyTypesManager;

    @Mock
    private NestedPropertiesManager nestedPropertiesManager;

    @Mock
    private PasswordDecryptionService passwordDecryptionService;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    private ConfigurableEnvironment environment;

    @Mock
    private PropertyProviderHelper propertyProviderHelper;

    @Mock
    private PasswordEncryptionService passwordEncryptionService;

    @Mock
    private DomibusPropertyWriteValidator domibusPropertyWriteValidator;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    private PropertyChangeManager propertyChangeManager;

    @Mock
    private PropertyOperationExecutor propertyOperationExecutor;

    private final String propertyName = "domibus.property.name";
    private final String propertyValue = "domibus.property.value";
    private final Domain domain = new Domain("domain1", "Domain 1");

    @Test
    public void setPropertyWithCurrentDomain(@Mock DomibusPropertyMetadata metadata) {
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(metadata);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(domain);
        when(passwordEncryptionService.encryptPropertyIfApplicable(domain, propertyName, propertyValue)).thenReturn(propertyValue);
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            return null;
        }).when(propertyOperationExecutor).execute(eq(domain), any(Runnable.class));
        domibusPropertyManager.setProperty(domain, propertyName, propertyValue, true);
        verify(propertyChangeManager).setInternalOrExternalProperty(domain, propertyName, propertyValue, true);
    }

    @Test
    public void getDomainTitle(@Mock Domain domain, @Mock DomibusPropertyMetadata metadata) {
        when(globalPropertyMetadataManager.getPropertyMetadata(DOMAIN_TITLE)).thenReturn(metadata);
        String domainTitle = StringUtils.repeat("X", 52);
        when(propertyProviderDispatcher.getInternalOrExternalProperty(DOMAIN_TITLE, domain)).thenReturn(domainTitle);

        String newDomainTitle = domibusPropertyManager.getDomainTitle(domain);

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

            domibusPropertyManager.loadProperties(domain, propertiesFilePath);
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
