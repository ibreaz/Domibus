package eu.domibus.core.plugin.validation;

import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.plugin.DomibusPluginApiVersionProvider;
import eu.domibus.plugin.PluginApiVersionReader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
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
@Disabled("Temporary fix forDomibus build, the Api version checking will be parametrized")
public class DomibusApiSpiVersionValidatorIT {

    private DomibusVersionComparator versionComparator;
    private final PluginApiVersionReader pluginApiVersionReader = new PluginApiVersionReader();

    @BeforeEach
    public void setUp() {
        versionComparator = new DomibusVersionComparator();
    }

    @Test
    public void testLoadSupportedRanges() {
        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), versionComparator, pluginApiVersionReader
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
        Mockito.when(pluginProvider.getDomibusPluginApiVersion()).thenReturn("5.2.2-JEE10-SNAPSHOT");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList((eu.domibus.plugin.BackendConnector<?, ?>) pluginProvider),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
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
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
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
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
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
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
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
                Collections.emptyList(),
                Collections.singletonList(legacyConfigSpi),
                Collections.singletonList(legacyMshSpi),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }

    @Test
    public void testValidationSuccessForExternalExtensions() {
        // DSS Crypto SPI
        eu.domibus.core.crypto.spi.DomainCryptoServiceSpi dssCryptoSpi = Mockito.mock(eu.domibus.core.crypto.spi.DomainCryptoServiceSpi.class, Mockito.withSettings().extraInterfaces(eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider.class));
        Mockito.when(((eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider) dssCryptoSpi).getDomibusIamSpiVersion()).thenReturn("5.2.2-JEE10-SNAPSHOT");

        // UUMDS Authorization SPI
        eu.domibus.core.crypto.spi.AuthorizationServiceSpi uumdsAuthSpi = Mockito.mock(eu.domibus.core.crypto.spi.AuthorizationServiceSpi.class, Mockito.withSettings().extraInterfaces(eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider.class));
        Mockito.when(((eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider) uumdsAuthSpi).getDomibusIamSpiVersion()).thenReturn("5.2.2-JEE10-SNAPSHOT");

        // S3 Configuration Provider SPI
        eu.domibus.configuration.spi.DomibusConfigurationManagerSpi s3ConfigSpi = Mockito.mock(eu.domibus.configuration.spi.DomibusConfigurationManagerSpi.class, Mockito.withSettings().extraInterfaces(eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider.class));
        Mockito.when(((eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider) s3ConfigSpi).getDomibusConfigurationSpiVersion()).thenReturn("5.2.2-JEE10-SNAPSHOT");

        // S3 Payload Manager SPI
        eu.domibus.core.spi.payload.DomibusPayloadManagerSpi s3PayloadSpi = Mockito.mock(eu.domibus.core.spi.payload.DomibusPayloadManagerSpi.class, Mockito.withSettings().extraInterfaces(eu.domibus.core.spi.DomibusMshSpiVersionProvider.class));
        Mockito.when(((eu.domibus.core.spi.DomibusMshSpiVersionProvider) s3PayloadSpi).getDomibusMshSpiVersion()).thenReturn("5.2.2-JEE10-SNAPSHOT");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.singletonList(dssCryptoSpi),
                Collections.singletonList(uumdsAuthSpi),
                Collections.singletonList(s3ConfigSpi),
                Collections.emptyList(),
                Collections.singletonList(s3PayloadSpi),
                versionComparator,
                pluginApiVersionReader
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }
}
