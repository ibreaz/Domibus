package eu.domibus.core.plugin.validation;

import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.plugin.DomibusPluginApiVersionProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.Properties;

/**
 * Integration test for DomibusApiSpiVersionValidator validating API/SPI startup version checking logic.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public class DomibusApiSpiVersionValidatorIT {

    private DomibusVersionComparator versionComparator;

    @BeforeEach
    public void setUp() {
        versionComparator = new DomibusVersionComparator();
    }

    @Test
    public void testLoadSupportedRanges() {
        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), versionComparator
        );
        Properties ranges = validator.loadSupportedRanges();
        Assertions.assertNotNull(ranges);
        Assertions.assertEquals("5.2.1", ranges.getProperty(DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MIN));
        Assertions.assertNotNull(ranges.getProperty(DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MAX));
    }

    @Test
    public void testValidationSuccessWhenCompatible() {
        DomibusPluginApiVersionProvider pluginProvider = Mockito.mock(DomibusPluginApiVersionProvider.class, Mockito.withSettings().extraInterfaces(eu.domibus.plugin.BackendConnector.class));
        Mockito.when(((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider).getName()).thenReturn("testBackendPlugin");
        Mockito.when(pluginProvider.getDomibusPluginApiVersion()).thenReturn("5.2.2-JEE-10-SNAPSHOT");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }

    @Test
    public void testValidationFailsWhenVersionIncompatible() {
        DomibusPluginApiVersionProvider pluginProvider = Mockito.mock(DomibusPluginApiVersionProvider.class, Mockito.withSettings().extraInterfaces(eu.domibus.plugin.BackendConnector.class));
        Mockito.when(((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider).getName()).thenReturn("oldPlugin");
        Mockito.when(pluginProvider.getDomibusPluginApiVersion()).thenReturn("5.1.0");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator
        );

        DomibusApiSpiVersionException exception = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                validator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(exception.getMessage().contains("Compatibility validation failed"));
    }

    @Test
    public void testValidationFailsWhenVersionMissing() {
        DomibusPluginApiVersionProvider pluginProvider = Mockito.mock(DomibusPluginApiVersionProvider.class, Mockito.withSettings().extraInterfaces(eu.domibus.plugin.BackendConnector.class));
        Mockito.when(((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider).getName()).thenReturn("brokenPlugin");
        Mockito.when(pluginProvider.getDomibusPluginApiVersion()).thenReturn(null);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator
        );

        DomibusApiSpiVersionException exception = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                validator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(exception.getMessage().contains("missing version information"));
    }

    @Test
    public void testValidationWarnsWhenNotImplementingVersionProvider() {
        eu.domibus.plugin.BackendConnector<?, ?> legacyConnector = Mockito.mock(eu.domibus.plugin.BackendConnector.class);
        Mockito.when(legacyConnector.getName()).thenReturn("legacyBackendPlugin");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList(legacyConnector),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }

    @Test
    public void testValidationWarnsWhenSpiNotImplementingVersionProvider() {
        eu.domibus.core.crypto.spi.DomainCryptoServiceSpi legacyCryptoSpi = Mockito.mock(eu.domibus.core.crypto.spi.DomainCryptoServiceSpi.class);
        eu.domibus.configuration.spi.DomibusConfigurationManagerSpi legacyConfigSpi = Mockito.mock(eu.domibus.configuration.spi.DomibusConfigurationManagerSpi.class);
        eu.domibus.api.message.validation.UserMessageValidatorSpiService legacyMshSpi = Mockito.mock(eu.domibus.api.message.validation.UserMessageValidatorSpiService.class);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.singletonList(legacyCryptoSpi),
                Collections.singletonList(legacyConfigSpi),
                Collections.singletonList(legacyMshSpi),
                versionComparator
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }
}
