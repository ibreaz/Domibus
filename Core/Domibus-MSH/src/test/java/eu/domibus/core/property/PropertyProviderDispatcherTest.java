package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.util.ClassUtil;
import eu.domibus.core.cache.DomibusCacheService;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 */

@ExtendWith(MockitoExtension.class)
public class PropertyProviderDispatcherTest {

    @InjectMocks
    PropertyProviderDispatcher propertyProviderDispatcher;

    @Mock
    ClassUtil classUtil;

    @Mock
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    PropertyChangeManager propertyChangeManager;

    @Mock
    PropertyRetrieveManager propertyRetrieveManager;

    @Mock
    PrimitivePropertyTypesManager primitivePropertyTypesManager;

    @Mock
    PropertyProviderHelper propertyProviderHelper;

    @Mock
    DomibusPropertyMetadata propMeta;

    @Spy
    DomibusCacheService domibusCacheService = new DomibusCacheService();

    private final String propertyName = "domibus.property.name";
    private final String propertyValue = "domibus.property.value";
    private final Domain domain = new Domain("domain1", "Domain 1");

    @Test
    public void getInternalOrExternalProperty_internal() {
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(true);

        PropertyProviderDispatcher spyDispatcher = spy(propertyProviderDispatcher);
        doReturn(propertyValue).when(spyDispatcher).getInternalPropertyValue(domain, propertyName);

        String result = spyDispatcher.getInternalOrExternalProperty(propertyName, domain);
        assertEquals(propertyValue, result);

        verify(spyDispatcher).getInternalPropertyValue(domain, propertyName);
        verify(globalPropertyMetadataManager, never()).getManagerForProperty(propertyName);
        verify(spyDispatcher, never()).getExternalPropertyValue(anyString(), any(), any());
    }

    @Test
    public void getInternalOrExternalProperty_external() {
        DomibusPropertyManagerExt manager = mock(DomibusPropertyManagerExt.class);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(false);
        when(globalPropertyMetadataManager.getManagerForProperty(propertyName)).thenReturn(manager);

        PropertyProviderDispatcher spyDispatcher = spy(propertyProviderDispatcher);
        doReturn(propertyValue).when(spyDispatcher).getExternalPropertyValue(propertyName, domain, manager);

        String result = spyDispatcher.getInternalOrExternalProperty(propertyName, domain);
        assertEquals(propertyValue, result);

        verify(spyDispatcher).getExternalPropertyValue(propertyName, domain, manager);
        verify(spyDispatcher, never()).getInternalPropertyValue(domain, propertyName);
    }

    @Test
    void getInternalOrExternalProperty_external_error() {
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(false);
        when(globalPropertyMetadataManager.getManagerForProperty(propertyName)).thenReturn(null);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyProviderDispatcher.getInternalOrExternalProperty(propertyName, domain));
    }

    @Test
    public void setInternalOrExternalProperty_internal() {
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(true);

        PropertyProviderDispatcher spyDispatcher = spy(propertyProviderDispatcher);
        doNothing().when(spyDispatcher).setInternalPropertyValue(domain, propertyName, propertyValue, true);

        spyDispatcher.setInternalOrExternalProperty(domain, propertyName, propertyValue, true);

        verify(spyDispatcher).setInternalPropertyValue(domain, propertyName, propertyValue, true);
        verify(globalPropertyMetadataManager, never()).getManagerForProperty(propertyName);
        verify(spyDispatcher, never()).setExternalPropertyValue(eq(domain), eq(propertyName), eq(propertyValue), eq(true), any());
    }

    @Test
    public void setInternalOrExternalProperty_external() {
        DomibusPropertyManagerExt manager = mock(DomibusPropertyManagerExt.class);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(false);
        when(globalPropertyMetadataManager.getManagerForProperty(propertyName)).thenReturn(manager);

        PropertyProviderDispatcher spyDispatcher = spy(propertyProviderDispatcher);
        doNothing().when(spyDispatcher).setExternalPropertyValue(domain, propertyName, propertyValue, true, manager);

        spyDispatcher.setInternalOrExternalProperty(domain, propertyName, propertyValue, true);

        verify(spyDispatcher, never()).setInternalPropertyValue(domain, propertyName, propertyValue, true);
        verify(spyDispatcher).setExternalPropertyValue(domain, propertyName, propertyValue, true, manager);
    }

    @Test
    void setInternalOrExternalProperty_external_error() {
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);
        when(propMeta.isStoredGlobally()).thenReturn(false);
        when(globalPropertyMetadataManager.getManagerForProperty(propertyName)).thenReturn(null);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyProviderDispatcher.setInternalOrExternalProperty(domain, propertyName, propertyValue, true));
    }

    @Test
    public void getPropertyValue() {
        DomibusPropertyManagerExt propertyManager = mock(DomibusPropertyManagerExt.class);
        String propertyName = "prop1";
        // first call takes the no-domain branch, second one falls back to the current domain
        when(classUtil.isMethodDefined(propertyManager, "getKnownPropertyValue", new Class[]{String.class})).thenReturn(true, false);
        when(propertyProviderHelper.getCurrentDomainCode()).thenReturn("default");

        propertyProviderDispatcher.getExternalModulePropertyValue(propertyManager, propertyName);
        verify(propertyManager).getKnownPropertyValue(propertyName);

        propertyProviderDispatcher.getExternalModulePropertyValue(propertyManager, propertyName);
        verify(propertyProviderHelper, atLeastOnce()).getCurrentDomainCode();
        verify(propertyManager).getKnownPropertyValue("default", propertyName);
    }


    @Test
    public void getExternalPropertyValue_noDomain() {
        DomibusPropertyManagerExt manager = mock(DomibusPropertyManagerExt.class);
        String propertyName = "propertyName";
        String propertyValue = "propertyValue";
        PropertyProviderDispatcher spyDispatcher = spy(propertyProviderDispatcher);
        doReturn(propertyValue).when(spyDispatcher).getExternalModulePropertyValue(manager, propertyName);

        String result = spyDispatcher.getExternalPropertyValue(propertyName, null, manager);

        assertEquals(propertyValue, result);
        verify(spyDispatcher, times(1)).getExternalModulePropertyValue(manager, propertyName);
    }

    @Test
    public void getExternalPropertyValue_domain() {
        DomibusPropertyManagerExt manager = mock(DomibusPropertyManagerExt.class);
        Domain domainMock = mock(Domain.class);
        String propertyName = "propertyName";
        String propertyValue = "propertyValue";
        when(domainMock.getCode()).thenReturn("domainCode");
        when(manager.getKnownPropertyValue("domainCode", propertyName)).thenReturn(propertyValue);

        String result = propertyProviderDispatcher.getExternalPropertyValue(propertyName, domainMock, manager);
        assertEquals(propertyValue, result);
        verify(manager, times(1)).getKnownPropertyValue("domainCode", propertyName);
    }

}
