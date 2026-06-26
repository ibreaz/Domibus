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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PropertyProviderHelperTest {

    @InjectMocks
    PropertyProviderHelper propertyProviderHelper;

    @Mock
    ConfigurableEnvironment environment;

    private String propertyName = "domibus.property.name";
    private String propertyValue = "domibus.property.value";
    private Domain domain = new Domain("domain1", "Domain 1");

    @Test
    @Disabled("EDELIVERY-16641")
    public void filterPropertiesName(@Mock PropertySource propertySource,
            @Mock Predicate<String> predicate) {
        MutablePropertySources propertySources = new MutablePropertySources();
        propertySources.addFirst(propertySource);
        when(environment.getPropertySources()).thenReturn(propertySources);

        propertyProviderHelper.filterPropertyNames(predicate);
        verify(propertyProviderHelper).filterPropertySource(predicate, propertySource);

        verify(propertyProviderHelper).filterPropertySource(any(Predicate.class), any(PropertySource.class));
    }

    @Test
    public void getCacheKeyValue_globalMetadata_usesGlobalPrefix() {
        DomibusPropertyMetadata propertyMetadata = mock(DomibusPropertyMetadata.class);
        when(propertyMetadata.isDomain()).thenReturn(false);
        when(propertyMetadata.getName()).thenReturn(propertyName);

        String cacheKey = propertyProviderHelper.getCacheKeyValue(domain, propertyMetadata);

        assertEquals("global:" + propertyName, cacheKey);
    }

}
