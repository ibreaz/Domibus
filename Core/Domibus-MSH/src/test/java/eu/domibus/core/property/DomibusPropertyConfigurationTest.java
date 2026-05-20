package eu.domibus.core.property;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.io.Resource;

import java.io.File;
import java.io.IOException;

import static eu.domibus.api.property.DomibusPropertyProvider.DOMIBUS_PROPERTY_FILE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusPropertyConfigurationTest {

    @InjectMocks
    DomibusPropertyConfiguration domibusPropertyConfiguration;

    @Test
    public void domibusDefaultProperties(@Mock PropertiesFactoryBean propertiesFactoryBean) throws IOException {

        domibusPropertyConfiguration.domibusDefaultProperties();
        Resource[] locations = null;
        Assertions.assertEquals("domibus-default.properties", locations[0].getFilename());
        Assertions.assertEquals(DOMIBUS_PROPERTY_FILE, locations[1].getFilename());
        verify(propertiesFactoryBean).setLocations(locations = any());

    }

    @Test
    public void propertySourcesPlaceholderConfigurer(@Mock PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer) {
        domibusPropertyConfiguration.propertySourcesPlaceholderConfigurer();
        Boolean ignoreResourceNotFound = null;
        Boolean ignoreUnresolvablePlaceholders = null;

        Assertions.assertEquals(true, ignoreResourceNotFound);
        Assertions.assertEquals(true, ignoreUnresolvablePlaceholders);
        verify(propertySourcesPlaceholderConfigurer).setIgnoreResourceNotFound(ignoreResourceNotFound = any());
        verify(propertySourcesPlaceholderConfigurer).setIgnoreUnresolvablePlaceholders(ignoreUnresolvablePlaceholders = any());
    }
}
