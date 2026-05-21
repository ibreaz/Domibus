package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@SuppressWarnings("ConstantConditions")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-6896")
public class PropertyRetrieveManagerTest {

    @InjectMocks
    PropertyRetrieveManager propertyRetrieveManager;

    @Mock
    protected Properties domibusDefaultProperties;

    @Mock
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    ConfigurableEnvironment environment;

    @Mock
    private PropertyProviderHelper propertyProviderHelper;

    private final String propertyName = "domibus.property.name";
    private final String propertyValue = "domibus.property.value";
    private final Domain domain = new Domain("domain1", "Domain 1");

    @Test
    public void getPropertyOnlyGlobal() {
        DomibusPropertyMetadata global = DomibusPropertyMetadata.getReadOnlyGlobalProperty(propertyName);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(global);
        when(propertyRetrieveManager.getGlobalProperty(global, null)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager).getGlobalProperty(global, null);
        verify(propertyProviderHelper, never()).isMultiTenantAware();
    }

    @Test
    public void getPropertySingleTenancy() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.GLOBAL_AND_DOMAIN, false);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(false);
        when(propertyRetrieveManager.getGlobalProperty(prop, null)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
    }

    @Test
    public void getProperty_MultiTenancy_Domain() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN_AND_SUPER, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(domain);
        when(propertyRetrieveManager.getDomainOrDefaultValue(prop, domain)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager, never()).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager).getDomainOrDefaultValue(prop, domain);
    }

    @Test
    void getProperty_MultiTenancy_NotDomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.SUPER, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(domain);

        Assertions.assertThrows(DomibusPropertyException.class, () -> propertyRetrieveManager.getInternalProperty(propertyName));
        verify(propertyRetrieveManager, never()).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager, never()).getDomainOrDefaultValue(prop, domain);
    }

    @Test
    public void getProperty_MultiTenancy_NullDomain_GlobalProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.GLOBAL_AND_DOMAIN, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(null);
        when(propertyRetrieveManager.getGlobalProperty(prop, null)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager, never()).getDomainOrDefaultValue(prop, domain);
    }

    @Test
    public void getProperty_MultiTenancy_NullDomain_SuperProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN_AND_SUPER, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(null);
        when(propertyRetrieveManager.getSuperOrDefaultValue(prop)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager, never()).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager).getSuperOrDefaultValue(prop);
    }

    @Test
    void getProperty_MultiTenancy_NullDomain_DomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getCurrentDomain()).thenReturn(null);

        Assertions.assertThrows(DomibusPropertyException.class, () -> propertyRetrieveManager.getInternalProperty(propertyName));
        verify(propertyRetrieveManager, never()).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager, never()).getSuperOrDefaultValue(prop);
    }

    @Test
    public void getDomainProperty_SingleTenancy() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(false);
        when(propertyRetrieveManager.getGlobalProperty(prop, null)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(domain, propertyName);
        assertEquals(propertyValue, result);
        verify(propertyRetrieveManager).getGlobalProperty(prop, null);
        verify(propertyProviderHelper).isMultiTenantAware();
    }

    @Test
    void getDomainProperty_MultiTenancy_NoDomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.GLOBAL, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);

        Assertions.assertThrows(DomibusPropertyException.class, () -> propertyRetrieveManager.getInternalProperty(domain, propertyName));
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager, never()).getGlobalProperty(prop, null);
    }

    @Test
    public void getDomainProperty_MultiTenancy_DomainProp() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(prop);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyRetrieveManager.getDomainOrDefaultValue(prop, domain)).thenReturn(propertyValue);

        String result = propertyRetrieveManager.getInternalProperty(domain, propertyName);
        assertEquals(propertyValue, result);
        verify(propertyProviderHelper).isMultiTenantAware();
        verify(propertyRetrieveManager).getDomainOrDefaultValue(prop, domain);
    }

    @Test
    public void getDomainOrDefaultValue_SpecificValue() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);

        String propertyKey = domain.getCode() + "." + propertyName;

        when(propertyProviderHelper.getPropertyKeyForDomain(domain, prop.getName())).thenReturn(propertyKey);

        when(propertyRetrieveManager.getPropertyValue(propertyKey, null, prop)).thenReturn(propertyValue);

        String res = propertyRetrieveManager.getDomainOrDefaultValue(prop, domain);

        assertEquals(propertyValue, res);
        verify(propertyRetrieveManager, never()).getPropertyValue(prop.getName(), null, prop);
    }

    @Test
    public void getDomainOrDefaultValue_Fallback() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);

        String propertyKey = domain.getCode() + "." + propertyName;

        when(propertyProviderHelper.getPropertyKeyForDomain(domain, prop.getName())).thenReturn(propertyKey);

        when(propertyRetrieveManager.getPropertyValue(propertyKey, null, prop)).thenReturn(null);

        when(propertyRetrieveManager.getPropertyValue(prop.getName(), null, prop)).thenReturn(propertyValue);

        String res = propertyRetrieveManager.getDomainOrDefaultValue(prop, domain);

        assertEquals(propertyValue, res);
        verify(propertyRetrieveManager).getPropertyValue(prop.getName(), null, prop);
    }

    @Test
    public void getDomainOrDefaultValue_NoFallback() {
        DomibusPropertyMetadata prop = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, false);

        String propertyKey = domain.getCode() + "." + propertyName;

        when(propertyProviderHelper.getPropertyKeyForDomain(domain, prop.getName())).thenReturn(propertyKey);

        when(propertyRetrieveManager.getPropertyValue(propertyKey, null, prop)).thenReturn(null);

        String res = propertyRetrieveManager.getDomainOrDefaultValue(prop, domain);

        assertNull(res);
        verify(propertyRetrieveManager, never()).getPropertyValue(prop.getName(), null, prop);
    }

}
