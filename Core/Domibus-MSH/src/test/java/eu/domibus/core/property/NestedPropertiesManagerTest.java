package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyMetadata;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class NestedPropertiesManagerTest {

    @InjectMocks
    NestedPropertiesManager nestedPropertiesManager;

    @Mock
    PropertyProviderHelper propertyProviderHelper;

    @Mock
    ConfigurableEnvironment environment;

    @Test
    public void testGetNestedProperties(@Mock DomibusPropertyMetadata prop) {
        String prefix = "routing";

        Set<String> propertiesStartingWithPrefix = new HashSet<>();
        propertiesStartingWithPrefix.add("routing.rule1");
        propertiesStartingWithPrefix.add("routing.rule1.queue");
        propertiesStartingWithPrefix.add("routing.rule1.service");
        when(prop.getName()).thenReturn(prefix);
        when(propertyProviderHelper.filterPropertyNames(any(Predicate.class))).thenReturn(propertiesStartingWithPrefix);

        List<String> nestedProperties = nestedPropertiesManager.getNestedProperties(prop);
        Assertions.assertEquals(3, nestedProperties.size());
        Assertions.assertTrue(nestedProperties.contains("rule1"));
    }

    @Test
    public void getPropertyPrefix(@Mock DomibusPropertyMetadata prop) {
        String prefix = "domain1.rule1";
        NestedPropertiesManager spyManager = spy(nestedPropertiesManager);
        doReturn(prefix).when(spyManager).computePropertyPrefix(any(Domain.class), eq(prop));

        String propertyPrefix = spyManager.getPropertyPrefix(DomainService.DEFAULT_DOMAIN, prop);
        assertEquals(prefix + NAME_SEPARATOR, propertyPrefix);
        verify(spyManager).computePropertyPrefix(any(Domain.class), eq(prop));
    }

    @Test
    public void getPropertyPrefixForMultitenancy(@Mock DomibusPropertyMetadata prop) {
        String domainPrefix = "default.rule1";
        String propertyPrefix = domainPrefix + ".";
        NestedPropertiesManager spyManager = spy(nestedPropertiesManager);
        doReturn(domainPrefix).when(spyManager).computePropertyPrefix(DomainService.DEFAULT_DOMAIN, prop);

        String propertyName = spyManager.getPropertyPrefix(DomainService.DEFAULT_DOMAIN, prop);
        assertEquals(propertyPrefix, propertyName);
    }

    @Test
    public void computePropertyPrefixForDefaultDomain(@Mock DomibusPropertyMetadata prop) {
        String propPrefix = "rule1";
        when(prop.getName()).thenReturn(propPrefix);
        when(prop.isOnlyGlobal()).thenReturn(false);
        when(prop.isDomain()).thenReturn(true);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getPropertyKeyForDomain(DomainService.DEFAULT_DOMAIN, propPrefix)).thenReturn(DomainService.DEFAULT_DOMAIN.getCode() + NAME_SEPARATOR + propPrefix);

        String value = nestedPropertiesManager.computePropertyPrefix(DomainService.DEFAULT_DOMAIN, prop);

        Assertions.assertEquals(DomainService.DEFAULT_DOMAIN.getCode() + NAME_SEPARATOR + propPrefix, value);
    }

    @Test
    public void computePropertyPrefix(@Mock Domain domain, @Mock DomibusPropertyMetadata prop) {
        String domainCode = "digit";
        String propPrefix = "propPrefix";
        when(prop.getName()).thenReturn(propPrefix);
        when(prop.isOnlyGlobal()).thenReturn(false);
        when(prop.isDomain()).thenReturn(true);
        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);
        when(propertyProviderHelper.getPropertyKeyForDomain(domain, propPrefix)).thenReturn(domainCode + NAME_SEPARATOR + propPrefix);

        String value = nestedPropertiesManager.computePropertyPrefix(domain, prop);

        Assertions.assertEquals(domainCode + NAME_SEPARATOR + propPrefix, value);
    }
}
