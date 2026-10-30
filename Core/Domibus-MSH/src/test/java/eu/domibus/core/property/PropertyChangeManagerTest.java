package eu.domibus.core.property;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyChangeNotifier;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.util.RegexUtil;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.property.vault.DomibusVaultPropertyProvider;
import eu.domibus.core.property.vault.PropertyVaultHelper;
import eu.domibus.core.util.backup.BackupService;
import eu.europa.ec.edelivery.vault.api.VaultApi;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PropertyChangeManagerTest {

    @InjectMocks
    @Spy
    PropertyChangeManager propertyChangeManager;

    @Mock
    DomibusCacheService domibusCacheService;

    @Mock
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    PropertyRetrieveManager propertyRetrieveManager;

    @Mock
    DomibusVaultPropertyProvider domibusVaultPropertyProvider;

    @Mock
    PropertyVaultHelper propertyVaultHelper;

    @Mock
    VaultApi vaultApi;

    @Mock
    PropertyProviderHelper propertyProviderHelper;

    @Mock
    ConfigurableEnvironment environment;

    @Mock
    DomibusPropertyChangeNotifier propertyChangeNotifier;

    @Mock
    @Qualifier("domibusProperties")
    protected Properties domibusProperties;

    @Mock
    DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    DomibusCoreMapper coreMapper;

    @Mock
    BackupService backupService;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    RegexUtil regexUtil;
    ;

    Map<String, DomibusPropertyMetadata> props;
    String domainCode = "domain1";
    Domain domain = new Domain(domainCode, "DomainName1");

    private String propertyName = "domibus.property.name";
    private String propertyValue = "domibus.property.value";
    private MutablePropertySources propertySources;
    private DomibusPropertiesPropertySource propertySourceName;
    private DomibusPropertiesPropertySource propertySourceUpdated;

    @BeforeEach
    public void setUp() {
        props = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(DOMIBUS_UI_TITLE_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_EMAIL, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN, DomibusPropertyMetadata.Usage.DOMAIN, false),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_PORT),
        }).collect(Collectors.toMap(DomibusPropertyMetadata::getName, x -> x));

        propertySources = new MutablePropertySources();
        propertySourceName = new DomibusPropertiesPropertySource(DomibusPropertiesPropertySource.NAME, new Properties());
        propertySources.addLast(propertySourceName);
        propertySourceUpdated = new DomibusPropertiesPropertySource(DomibusPropertiesPropertySource.UPDATED_PROPERTIES_NAME, new Properties());
        propertySources.addLast(propertySourceUpdated);
    }

    @Test
    public void setPropertyValue() {
        String propValue = "propValue";
        String propertyName = DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN;
        DomibusPropertyMetadata propMeta = props.get(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN);
        String oldValue = "old_value";

        // Mockito stubbing
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName))
                .thenReturn(props.get(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN));
        when(propertyRetrieveManager.getPropertyValue(propertyName, domain, propMeta))
                .thenReturn(oldValue);
        when(environment.getPropertySources())
                .thenReturn(propertySources);

        doNothing()
                .when(propertyChangeManager).saveInFileOrExternalRepository(
                        any(),
                        anyString(),
                        anyString(),
                        anyString());

        propertyChangeManager.setPropertyValue(domain, propertyName, propValue, true);

        verify(propertyChangeManager).doSetPropertyValue(domain, propMeta, propertyName, propValue);
        verify(propertyChangeManager).signalPropertyValueChanged(domain, propertyName, propValue, true, propMeta, oldValue);
    }

    @Test
    public void setPropertyValue_MultiTenancy_Domain_DomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        String propKey = domain.getCode() + "." + propertyName;

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.getPropertyKeyForDomain(domain, propertyName)).thenReturn(propKey);

        doNothing().when(propertyChangeManager).setValueInDomibusPropertySource(propKey, propertyValue);
        doNothing().when(propertyChangeManager).saveInFileOrExternalRepository(eq(domain), eq(propertyName), eq(propertyValue), anyString());

        propertyChangeManager.doSetPropertyValue(domain, prop, propertyName, propertyValue);

        verify(propertyChangeManager).setValueInDomibusPropertySource(propKey, propertyValue);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void setPropertyValue_vaultDeclaresOnlyDynamicChildren(boolean dynamicChild) {
        DomibusPropertyMetadata prop = configureVaultProperty(dynamicChild);
        String propKey = domain.getCode() + "." + propertyName;
        when(environment.getPropertySources()).thenReturn(propertySources);
        doNothing().when(propertyChangeManager).saveInFileOrExternalRepository(domain, propertyName, "", propKey);

        propertyChangeManager.doSetPropertyValue(domain, prop, propertyName, propertyValue);

        verify(vaultApi).storeSecret(propKey, propertyValue.getBytes(StandardCharsets.UTF_8));
        assertEquals(dynamicChild ? "" : null, propertySourceName.getProperty(propKey));
        assertEquals(dynamicChild ? "" : null, propertySourceUpdated.getProperty(propKey));
        Assertions.assertNull(propertySourceName.getProperty(propertyName));
        verify(propertyChangeManager, times(dynamicChild ? 1 : 0))
                .saveInFileOrExternalRepository(domain, propertyName, "", propKey);
        verify(propertyChangeManager, never()).saveInFileOrExternalRepository(domain, propertyName, propertyValue, propKey);
    }

    @Test
    void setPropertyValue_vaultFailureDoesNotDeclareChild() {
        DomibusPropertyMetadata prop = configureVaultProperty(true);
        String propKey = domain.getCode() + "." + propertyName;
        RuntimeException failure = new IllegalStateException("Vault unavailable");
        doThrow(failure).when(vaultApi).storeSecret(propKey, propertyValue.getBytes(StandardCharsets.UTF_8));

        Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class,
                () -> propertyChangeManager.doSetPropertyValue(domain, prop, propertyName, propertyValue)));

        verify(propertyChangeManager, never()).saveInFileOrExternalRepository(any(), anyString(), anyString(), anyString());
        verify(propertyChangeManager, never()).setValueInDomibusPropertySource(anyString(), anyString());
    }

    private DomibusPropertyMetadata configureVaultProperty(boolean dynamicChild) {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, false);
        prop.setDynamicChild(dynamicChild);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.getPropertyKeyForDomain(domain, propertyName)).thenReturn(domain.getCode() + "." + propertyName);
        when(propertyRetrieveManager.getInternalProperty(domain, DOMIBUS_PROPERTY_VAULT_ACTIVE)).thenReturn("true");
        when(domibusVaultPropertyProvider.getVaultProvider(domain)).thenReturn(vaultApi);
        when(propertyVaultHelper.isPropertyManagedInVault(eq(propertyName), eq(prop), any())).thenReturn(true);
        return prop;
    }

    @Test
    void computePropertyKeyInMultiTenancy_globalProperty_hasUnprefixedKey() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.GLOBAL, false);

        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);

        Assertions.assertEquals(propertyName, propertyChangeManager.computePropertyKeyInMultiTenancy(domain, propertyName));
        verifyNoInteractions(environment, domibusProperties);
    }

    @Test
    public void setPropertyValue_MultiTenancy_NoDomain_SuperProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN_AND_SUPER, true);
        String propKey = "super." + propertyName;

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.getPropertyKeyForSuper(propertyName)).thenReturn(propKey);

        doNothing().when(propertyChangeManager).setValueInDomibusPropertySource(propKey, propertyValue);
        doNothing().when(propertyChangeManager).saveInFileOrExternalRepository(eq(null), eq(propertyName), eq(propertyValue), anyString());

        propertyChangeManager.doSetPropertyValue(null, prop, propertyName, propertyValue);

        verify(propertyChangeManager).setValueInDomibusPropertySource(propKey, propertyValue);
    }

    @Test
    public void setPropertyValue_MultiTenancy_NoDomain_GlobalProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.GLOBAL_AND_DOMAIN, true);

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);

        doNothing().when(propertyChangeManager).setValueInDomibusPropertySource(propertyName, propertyValue);
        doNothing().when(propertyChangeManager).saveInFileOrExternalRepository(eq(null), eq(propertyName), eq(propertyValue), anyString());

        propertyChangeManager.doSetPropertyValue(null, prop, propertyName, propertyValue);

        verify(propertyChangeManager).setValueInDomibusPropertySource(propertyName, propertyValue);
    }

    @Test
    void setPropertyValue_MultiTenancy_NoDomain_DomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyChangeManager.doSetPropertyValue(null, prop, propertyName, propertyValue));

        verify(domibusProperties, never()).setProperty(propertyName, propertyValue);
    }

    @Test
    public void setPropertyValue_SingleTenancy() {
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(false);

        doNothing().when(propertyChangeManager).setValueInDomibusPropertySource(propertyName, propertyValue);
        doNothing().when(propertyChangeManager).saveInFileOrExternalRepository(eq(domain), eq(propertyName), eq(propertyValue), anyString());

        propertyChangeManager.doSetPropertyValue(domain, null, propertyName, propertyValue);

        verify(propertyChangeManager).setValueInDomibusPropertySource(propertyName, propertyValue);
    }

    @Test
    public void setValueInDomibusPropertySource() {

        when(environment.getPropertySources())
                .thenReturn(propertySources);

        propertyChangeManager.setValueInDomibusPropertySource(propertyName, propertyValue);

        assertEquals(propertyValue, propertySourceName.getProperty(propertyName));
        assertEquals(propertyValue, propertySourceUpdated.getProperty(propertyName));
    }

    @Test
    public void getPropertyValueAsInteger() {
        String propertyName = DOMIBUS_PROPERTY_BACKUP_PERIOD_MIN;
        String propertyValue = "12.555";
        Integer defaultValue = 24;

        when(propertyChangeManager.getInternalPropertyValue(domain, propertyName)).thenReturn(propertyValue);

        Integer propIntValue = propertyChangeManager.getPropertyValueAsInteger(domain, propertyName, defaultValue);
        assertEquals(defaultValue, propIntValue);
    }

    @Test
    void setInternalOrExternalProperty_external_error() {
        DomibusPropertyMetadata metadata = mock(DomibusPropertyMetadata.class);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(metadata);
        when(metadata.isStoredGlobally()).thenReturn(false);
        when(globalPropertyMetadataManager.getManagerForProperty(propertyName)).thenReturn(null);

        DomibusPropertyException failure = org.junit.jupiter.api.Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyChangeManager.setInternalOrExternalProperty(domain, propertyName, propertyValue, true));
        assertEquals("Could not find manager for not globally stored property " + propertyName, failure.getMessage());
    }

}
