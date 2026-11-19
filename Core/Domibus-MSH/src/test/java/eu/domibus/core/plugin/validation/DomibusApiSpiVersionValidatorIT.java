package eu.domibus.core.plugin.validation;

import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionMetadataException;
import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider;
import eu.domibus.core.configuration.DomibusConfigurationProviderFileSystem;
import eu.domibus.core.crypto.DefaultDomainCryptoServiceSpiImpl;
import eu.domibus.core.crypto.spi.AuthorizationServiceSpi;
import eu.domibus.core.crypto.spi.DefaultAuthorizationServiceSpiImpl;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider;
import eu.domibus.core.message.validation.UserMessageValidatorSpiServiceImpl;
import eu.domibus.core.payload.persistence.DatabasePayloadManagerSpi;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import eu.domibus.core.spi.DomibusMshSpiVersionProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.ext.domain.DomibusVersionMetadataException;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.DomibusPluginApiVersionProvider;
import eu.domibus.plugin.PluginApiVersionReader;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.cglib.proxy.Enhancer;
import org.springframework.cglib.proxy.NoOp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.support.AnnotationConfigContextLoader;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

/**
 * Integration test for {@link DomibusApiSpiVersionValidator} and {@link DomibusVersionComparator},
 * verifying Spring bean wiring, Maven-filtered classpath metadata, and API/SPI startup version range validation.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(loader = AnnotationConfigContextLoader.class)
public class DomibusApiSpiVersionValidatorIT {

    @Configuration
    @Import({
            DomibusVersionComparator.class,
            PluginApiVersionReader.class,
            DomibusApiSpiVersionValidator.class,
            DatabasePayloadManagerSpi.class
    })
    public static class TestSpringConfiguration {

        @Bean
        public BackendConnector<?, ?> defaultPluginConnector(PluginApiVersionReader versionReader) {
            String projectVersion = versionReader.readVersion("config/version.properties", "Artifact-Version");
            return createMockPluginConnector("defaultBackendPlugin", projectVersion);
        }

        @Bean
        public DomainCryptoServiceSpi defaultDomainCryptoSpi() {
            return Mockito.mock(DefaultDomainCryptoServiceSpiImpl.class, Mockito.CALLS_REAL_METHODS);
        }

        @Bean
        public AuthorizationServiceSpi defaultAuthorizationSpi(PluginApiVersionReader versionReader) {
            AuthorizationServiceSpi provider = Mockito.mock(AuthorizationServiceSpi.class,
                    Mockito.withSettings().extraInterfaces(DomibusIamSpiVersionProvider.class));
            Mockito.when(((DomibusIamSpiVersionProvider) provider).getDomibusIamSpiVersion())
                    .thenReturn(versionReader.readVersion("domibus/versions/domibus-iam-spi-version.properties", "domibus.iam.spi.version"));
            return provider;
        }

        @Bean
        public DomibusConfigurationManagerSpi domibusConfigurationProviderFileSystem() {
            return new DomibusConfigurationProviderFileSystem();
        }

        @Bean
        public UserMessageValidatorSpiService userMessageValidatorSpiService() {
            return new UserMessageValidatorSpiServiceImpl(Mockito.mock(UserMessageValidatorServiceDelegate.class));
        }
    }

    @Autowired
    private DomibusApiSpiVersionValidator springWiredValidator;

    @Autowired
    private DomibusVersionComparator versionComparator;

    @Autowired
    private PluginApiVersionReader pluginApiVersionReader;

    @Test
    public void testSpringWiredValidatorWithRealClasspathMetadata() {
        Assertions.assertDoesNotThrow(() -> springWiredValidator.validateApiAndSpiVersions());
    }

    @Test
    public void testLoadSupportedRanges() {
        Properties ranges = springWiredValidator.loadSupportedRanges();
        Assertions.assertNotNull(ranges, "Supported API/SPI ranges properties must not be null");

        String projectVersion = pluginApiVersionReader.readVersion("config/version.properties", "Artifact-Version");
        Assertions.assertTrue(StringUtils.isNotBlank(projectVersion), "Artifact-Version in config/version.properties must not be blank");

        assertValidContractRange(ranges, DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MIN, DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MAX, projectVersion);
        assertValidContractRange(ranges, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MIN, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MAX, projectVersion);
        assertValidContractRange(ranges, DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MIN, DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MAX, projectVersion);
        assertValidContractRange(ranges, DomibusApiSpiVersionValidator.MSH_SPI_KEY_MIN, DomibusApiSpiVersionValidator.MSH_SPI_KEY_MAX, projectVersion);
    }

    @Test
    public void testValidationSuccessWhenCompatible() {
        Properties ranges = springWiredValidator.loadSupportedRanges();
        String supportedMin = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MIN);
        String supportedMax = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MAX);

        BackendConnector<?, ?> minPluginProvider = createMockPluginConnector("minBackendPlugin", supportedMin);
        BackendConnector<?, ?> maxPluginProvider = createMockPluginConnector("maxBackendPlugin", supportedMax);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Arrays.asList(minPluginProvider, maxPluginProvider),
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
    public void testValidationSuccessForExternalExtensions() {
        Properties ranges = springWiredValidator.loadSupportedRanges();
        String iamSupportedMin = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MIN);
        String iamSupportedMax = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MAX);
        String configSupportedMin = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MIN);
        String configSupportedMax = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MAX);
        String mshSupportedMin = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.MSH_SPI_KEY_MIN);
        String mshSupportedMax = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.MSH_SPI_KEY_MAX);

        DomainCryptoServiceSpi dssCryptoSpi = mockIamCryptoSpi(iamSupportedMin);
        AuthorizationServiceSpi uumdsAuthSpi = mockIamAuthSpi(iamSupportedMax);
        DomibusConfigurationManagerSpi minConfigSpi = mockConfigSpi(configSupportedMin);
        DomibusConfigurationManagerSpi s3ConfigSpi = mockConfigSpi(configSupportedMax);
        UserMessageValidatorSpiService minMshSpi = mockUserMessageValidatorSpi(mshSupportedMin);
        DomibusPayloadManagerSpi s3PayloadSpi = mockPayloadManagerSpi(mshSupportedMax);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.singletonList(dssCryptoSpi),
                Collections.singletonList(uumdsAuthSpi),
                Arrays.asList(minConfigSpi, s3ConfigSpi),
                Collections.singletonList(minMshSpi),
                Collections.singletonList(s3PayloadSpi),
                versionComparator,
                pluginApiVersionReader
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }

    @Test
    public void testValidationFailsWhenVersionIncompatible() {
        BackendConnector<?, ?> pluginProvider = createMockPluginConnector("outdatedPlugin", "5.1.0");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList(pluginProvider),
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
        Assertions.assertTrue(exception.getMessage().contains("Compatibility validation failed"),
                "Unexpected exception message: " + exception.getMessage());
        Assertions.assertTrue(exception.getMessage().contains("[5.1.0]"),
                "Exception message should report declared version [5.1.0]: " + exception.getMessage());
    }

    @Test
    public void testValidationFailsWhenVersionMissing() {
        BackendConnector<?, ?> pluginProvider = createMockPluginConnector("brokenPlugin", null);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList(pluginProvider),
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
        Assertions.assertTrue(exception.getMessage().contains("missing version information"),
                "Exception message should report missing version information: " + exception.getMessage());
        Assertions.assertTrue(exception.getMessage().contains("[brokenPlugin]"),
                "Exception message should report component [brokenPlugin]: " + exception.getMessage());
    }

    @Test
    public void testValidationFailsWhenRangesResourceMissing() {
        PluginApiVersionReader missingResourceReader = Mockito.mock(PluginApiVersionReader.class);
        Mockito.when(missingResourceReader.getResourceAsStream(DomibusApiSpiVersionValidator.RANGES_RESOURCE))
                .thenReturn(null);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                missingResourceReader
        );

        DomibusApiSpiVersionException exception = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                validator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(exception.getMessage().contains(DomibusApiSpiVersionValidator.RANGES_RESOURCE),
                "Exception message should reference missing resource path: " + exception.getMessage());
    }

    @Test
    public void testValidationFailsForIncompatibleSpiContracts() {
        DomibusApiSpiVersionValidator iamValidator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.singletonList(mockIamCryptoSpi("5.1.0")),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
        );
        DomibusApiSpiVersionException iamException = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                iamValidator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(iamException.getMessage().contains("domibus-iam-spi"),
                "IAM SPI failure should name contract [domibus-iam-spi]: " + iamException.getMessage());

        DomibusApiSpiVersionValidator configValidator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(mockConfigSpi("")),
                Collections.emptyList(),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
        );
        DomibusApiSpiVersionException configException = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                configValidator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(configException.getMessage().contains("domibus-configuration-spi"),
                "Configuration SPI failure should name contract [domibus-configuration-spi]: " + configException.getMessage());

        DomibusApiSpiVersionValidator mshValidator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(mockPayloadManagerSpi("5.1.0")),
                versionComparator,
                pluginApiVersionReader
        );
        DomibusApiSpiVersionException mshException = Assertions.assertThrows(
                DomibusApiSpiVersionException.class,
                mshValidator::validateApiAndSpiVersions
        );
        Assertions.assertTrue(mshException.getMessage().contains("domibus-msh-spi"),
                "MSH SPI failure should name contract [domibus-msh-spi]: " + mshException.getMessage());
    }

    @Test
    public void testValidationWarnsWhenNotImplementingVersionProvider() {
        BackendConnector<?, ?> unversionedConnector = Mockito.mock(BackendConnector.class);
        Mockito.when(unversionedConnector.getName()).thenReturn("unversionedBackendPlugin");

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.singletonList(unversionedConnector),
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
        DomainCryptoServiceSpi unversionedCryptoSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        DomibusConfigurationManagerSpi unversionedConfigSpi = Mockito.mock(DomibusConfigurationManagerSpi.class);
        UserMessageValidatorSpiService unversionedMshSpi = Mockito.mock(UserMessageValidatorSpiService.class);

        DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                Collections.emptyList(),
                Collections.singletonList(unversionedCryptoSpi),
                Collections.emptyList(),
                Collections.singletonList(unversionedConfigSpi),
                Collections.singletonList(unversionedMshSpi),
                Collections.emptyList(),
                versionComparator,
                pluginApiVersionReader
        );

        Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
    }

    // Fixed regression examples; the current branch's supported bounds are checked separately from filtered metadata.
    @ParameterizedTest
    @CsvSource({
            "5.2.2-JEE10,          5.2.1, 5.2.2.1-JEE10-SNAPSHOT",
            "5.2.2-JEE10-SNAPSHOT, 5.2.1, 5.2.2.1-JEE10-SNAPSHOT",
            "5.2.2-JEE10,          5.2.1, 5.2.2.1-JEE10",
            "5.2.2-JEE8,           5.2.1, 5.2.2.1-JEE8-SNAPSHOT",
            "5.2.2-JEE10,          5.2.2.0-JEE10, 5.2.2.0-JEE10",
            "5.2.2.0-JEE10,        5.2.2-JEE10,   5.2.2-JEE10",
            "5.2.2-JEE8,           5.2.2.0-JEE8,  5.2.2.0-JEE8",
            "5.2.2.0-JEE8,         5.2.2-JEE8,    5.2.2-JEE8",
            "5.2.2-JEE10,          5.2.1, 6.0-SNAPSHOT",
            "5.2.1,                5.2.1, 5.2.2.1-JEE10-SNAPSHOT",
            "5.2.2-RC1,            5.2.1, 5.2.2",
            "5.2.2-JEE10,          '',    5.2.2.1-JEE10-SNAPSHOT",
            "5.2.2-JEE10,          5.2.1, ''"
    })
    public void testValidationSuccessAcrossPatchAndQualifiedRanges(String declaredVersion, String minVersion, String maxVersion) {
        for (Map.Entry<String, DomibusApiSpiVersionValidator> scenario : createValidatorsWithRange(declaredVersion, minVersion, maxVersion).entrySet()) {
            Assertions.assertDoesNotThrow(scenario.getValue()::validateApiAndSpiVersions, scenario.getKey());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "5.2.2-JEE10,     5.2.1,      5.2.2-JEE8",
            "5.2.2-JEE8,      5.2.1,      5.2.2.1-JEE10-SNAPSHOT",
            "5.2.1-JEE8,      5.2.1,      5.2.2-JEE10",
            "5.2.2-JEE10,     5.2.1-JEE8, 5.2.2-JEE10",
            "5.2.2.2-JEE10,   5.2.1,      5.2.2.1-JEE10",
            "5.2.1-RC1,       5.2.1,      5.2.2.1-JEE10",
            "5.2.0,           5.2.1,      5.2.2.1-JEE10",
            "-JEE10-SNAPSHOT, 5.2.1,      5.2.2.1-JEE10-SNAPSHOT"
    })
    public void testValidationFailsOnPlatformMismatchOrOutOfRange(String declaredVersion, String minVersion, String maxVersion) {
        for (Map.Entry<String, DomibusApiSpiVersionValidator> scenario : createValidatorsWithRange(declaredVersion, minVersion, maxVersion).entrySet()) {
            DomibusApiSpiVersionException exception = Assertions.assertThrows(
                    DomibusApiSpiVersionException.class,
                    scenario.getValue()::validateApiAndSpiVersions,
                    scenario.getKey()
            );
            String diagnostic = scenario.getKey() + ": " + exception.getMessage();
            Assertions.assertTrue(exception.getMessage().contains("Compatibility validation failed"), diagnostic);
            Assertions.assertTrue(exception.getMessage().contains("[" + declaredVersion + "]"), diagnostic);
            Assertions.assertTrue(exception.getMessage().contains("[" + minVersion + ", " + maxVersion + "]"), diagnostic);
        }
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    public void testRejectsCompatibleIamExtensionWithResourceCollision(boolean collidesWithCore, @TempDir Path tempDir) throws Exception {
        ClassLoader parent = DomibusIamSpiVersionProvider.class.getClassLoader();
        String resourcePath = "domibus/versions/domibus-iam-spi-version.properties";
        Assertions.assertNotNull(parent.getResource(resourcePath));
        if (!collidesWithCore) {
            resourcePath = "META-INF/shared-extension/version.properties";
        }
        String compatibleVersion = getValidatedRangeBound(springWiredValidator.loadSupportedRanges(),
                DomibusApiSpiVersionValidator.IAM_SPI_KEY_MAX);
        Path extensionsDir = Files.createDirectories(tempDir.resolve("extensions"));
        buildIamExtensionJar(tempDir.resolve("compile"), extensionsDir.resolve("colliding-iam.jar"),
                "CollidingIamExtension", compatibleVersion, resourcePath);
        if (!collidesWithCore) {
            buildIamExtensionJar(tempDir.resolve("compile-sibling"), extensionsDir.resolve("sibling.jar"),
                    "SiblingIamExtension", compatibleVersion, resourcePath);
        }

        try (PluginClassLoader loader = new PluginClassLoader(Set.of(extensionsDir.toFile()), parent)) {
            Assertions.assertEquals(2, Collections.list(loader.getResources(resourcePath)).size());
            AuthorizationServiceSpi provider = (AuthorizationServiceSpi) loader
                    .loadClass("eu.domibus.ext.test.CollidingIamExtension").getDeclaredConstructor().newInstance();
            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(), Collections.emptyList(), Collections.singletonList(provider),
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    versionComparator, pluginApiVersionReader);

            // A supported version must still be rejected when its resource path is duplicated.
            DomibusApiSpiVersionException exception = Assertions.assertThrows(DomibusApiSpiVersionException.class,
                    validator::validateApiAndSpiVersions);
            Assertions.assertInstanceOf(DomibusVersionMetadataException.class, exception.getCause());
            Assertions.assertTrue(exception.getMessage().contains("[CollidingIamExtension]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("[domibus-iam-spi]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains(resourcePath), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("occurs more than once"), exception.getMessage());
        }
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    public void testRejectsCompatibleConfigExtensionWithResourceCollision(boolean collidesWithCore, @TempDir Path tempDir) throws Exception {
        ClassLoader parent = DomibusConfigurationSpiVersionProvider.class.getClassLoader();
        String resourcePath = "domibus/versions/domibus-configuration-spi-version.properties";
        Assertions.assertNotNull(parent.getResource(resourcePath));
        if (!collidesWithCore) {
            resourcePath = "META-INF/shared-extension/version.properties";
        }
        String compatibleVersion = getValidatedRangeBound(springWiredValidator.loadSupportedRanges(),
                DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MAX);
        Path jar = tempDir.resolve("colliding-config.jar");
        buildConfigExtensionJar(tempDir.resolve("compile"), jar, "CollidingConfigExtension", compatibleVersion, resourcePath);
        Path sibling = tempDir.resolve("sibling.jar");
        if (!collidesWithCore) {
            buildConfigExtensionJar(tempDir.resolve("compile-sibling"), sibling, "SiblingConfigExtension", compatibleVersion, resourcePath);
        }

        try (URLClassLoader loader = new URLClassLoader(collidesWithCore ? new URL[]{jar.toUri().toURL()} : new URL[]{jar.toUri().toURL(), sibling.toUri().toURL()}, parent)) {
            Assertions.assertEquals(2, Collections.list(loader.getResources(resourcePath)).size());
            DomibusConfigurationManagerSpi provider = (DomibusConfigurationManagerSpi) loader
                    .loadClass("eu.domibus.ext.test.CollidingConfigExtension").getDeclaredConstructor().newInstance();
            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    Collections.singletonList(provider), Collections.emptyList(), Collections.emptyList(),
                    versionComparator, pluginApiVersionReader);

            DomibusApiSpiVersionException exception = Assertions.assertThrows(DomibusApiSpiVersionException.class,
                    validator::validateApiAndSpiVersions);
            Assertions.assertInstanceOf(DomibusConfigurationSpiVersionMetadataException.class, exception.getCause());
            Assertions.assertTrue(exception.getMessage().contains("[CollidingConfigExtension]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("[domibus-configuration-spi]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains(resourcePath), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("occurs more than once"), exception.getMessage());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "false, false, false, ''",
            "true,  false, false, ''",
            "false, true,  false, ''",
            "true,  true,  false, ''",
            "false, true,  true,  ''",
            "true,  true,  true,  ''"
    })
    public void testRejectsMissingVersionDeclaration(boolean configurationSpi, boolean filePresent,
                                                     boolean propertyPresent, String value,
                                                     @TempDir Path tempDir) throws Exception {
        String contract = configurationSpi ? "configuration" : "iam";
        String propertyName = "domibus." + contract + ".spi.version";
        String resourcePath = "domibus/versions/domibus-" + contract + "-spi-version.properties";
        ClassLoader parent = DomibusVersionComparator.class.getClassLoader();
        Assertions.assertNotNull(parent.getResource(resourcePath));
        // Without an extension resource, Core is the only match: duplicate detection alone cannot reject it.
        if (filePresent) {
            resourcePath = "META-INF/test-extension/" + contract + "/version.properties";
        }
        Map<String, String> resources = filePresent
                ? Collections.singletonMap(resourcePath, (propertyPresent ? propertyName : "unrelated.property") + "=" + value + "\n")
                : Collections.emptyMap();
        Path jar = tempDir.resolve("missing-declaration.jar");
        if (configurationSpi) {
            buildConfigExtensionJarWithResources(tempDir.resolve("compile"), jar, "IncompleteExtension", resourcePath, resources);
        } else {
            buildIamExtensionJarWithResources(tempDir.resolve("compile"), jar, "IncompleteExtension", resourcePath, resources);
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, parent)) {
            Assertions.assertEquals(1, Collections.list(loader.getResources(resourcePath)).size());
            Object provider = loader.loadClass("eu.domibus.ext.test.IncompleteExtension").getDeclaredConstructor().newInstance();
            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(), Collections.emptyList(),
                    configurationSpi ? Collections.emptyList() : Collections.singletonList((AuthorizationServiceSpi) provider),
                    configurationSpi ? Collections.singletonList((DomibusConfigurationManagerSpi) provider) : Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList(), versionComparator, pluginApiVersionReader);
            DomibusApiSpiVersionException exception = Assertions.assertThrows(DomibusApiSpiVersionException.class,
                    validator::validateApiAndSpiVersions);
            Assertions.assertTrue(exception.getMessage().contains("IncompleteExtension"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("missing version information"), exception.getMessage());
        }
    }

    @Test
    public void testExternalIamExtensionUsesUniqueResource(@TempDir Path tempDir) throws Exception {
        ClassLoader parentClassLoader = Thread.currentThread().getContextClassLoader();
        Assertions.assertNotNull(parentClassLoader.getResource("domibus/versions/domibus-iam-spi-version.properties"),
                "Parent classloader must expose Core's domibus-iam-spi-version.properties to verify shadowing protection");

        Properties ranges = springWiredValidator.loadSupportedRanges();
        String maxBound = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MAX);
        String incompatibleVersion = selectIncompatibleExtensionVersion(maxBound);

        Path extensionsDir = Files.createDirectories(tempDir.resolve("extensions"));
        buildIamExtensionJar(
                tempDir.resolve("compile-iam"),
                extensionsDir.resolve("external-iam-ext.jar"),
                "ExternalIamAuthExtension",
                incompatibleVersion
        );

        try (PluginClassLoader pluginClassLoader = new PluginClassLoader(Set.of(extensionsDir.toFile()), parentClassLoader)) {
            Class<?> extensionClass = pluginClassLoader.loadClass("eu.domibus.ext.test.ExternalIamAuthExtension");
            Assertions.assertSame(pluginClassLoader, extensionClass.getClassLoader());

            AuthorizationServiceSpi externalAuthSpi = (AuthorizationServiceSpi) extensionClass.getDeclaredConstructor().newInstance();
            Assertions.assertEquals(incompatibleVersion,
                    ((DomibusIamSpiVersionProvider) externalAuthSpi).getDomibusIamSpiVersion(),
                    "External IAM extension must read its own JAR version property rather than Core's parent resource");

            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.singletonList(externalAuthSpi),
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
            Assertions.assertTrue(exception.getMessage().contains("[ExternalIamAuthExtension]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("[" + incompatibleVersion + "]"), exception.getMessage());
        }
    }

    @Test
    public void testExternalConfigExtensionUsesUniqueResource(@TempDir Path tempDir) throws Exception {
        ClassLoader parentClassLoader = Thread.currentThread().getContextClassLoader();
        Assertions.assertNotNull(parentClassLoader.getResource("domibus/versions/domibus-configuration-spi-version.properties"),
                "Parent classloader must expose Core's domibus-configuration-spi-version.properties to verify shadowing protection");

        Properties ranges = springWiredValidator.loadSupportedRanges();
        String maxBound = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MAX);
        String incompatibleVersion = selectIncompatibleExtensionVersion(maxBound);

        Path configJar = tempDir.resolve("external-config-ext.jar");
        buildConfigExtensionJar(
                tempDir.resolve("compile-config"),
                configJar,
                "ExternalConfigManagerExtension",
                incompatibleVersion
        );

        try (URLClassLoader configClassLoader = new URLClassLoader(new URL[]{configJar.toUri().toURL()}, parentClassLoader)) {
            Class<?> extensionClass = configClassLoader.loadClass("eu.domibus.ext.test.ExternalConfigManagerExtension");
            Assertions.assertSame(configClassLoader, extensionClass.getClassLoader());

            DomibusConfigurationManagerSpi externalConfigSpi = (DomibusConfigurationManagerSpi) extensionClass.getDeclaredConstructor().newInstance();
            Assertions.assertEquals(incompatibleVersion,
                    ((DomibusConfigurationSpiVersionProvider) externalConfigSpi).getDomibusConfigurationSpiVersion(),
                    "External Configuration SPI must read its own JAR version property rather than Core's parent resource");

            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.singletonList(externalConfigSpi),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    versionComparator,
                    pluginApiVersionReader
            );

            DomibusApiSpiVersionException exception = Assertions.assertThrows(
                    DomibusApiSpiVersionException.class,
                    validator::validateApiAndSpiVersions
            );
            Assertions.assertTrue(exception.getMessage().contains("[ExternalConfigManagerExtension]"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("[" + incompatibleVersion + "]"), exception.getMessage());
        }
    }

    @Test
    public void testExternalExtensionMissingVersionResourceNotMaskedByParentOrSiblingJar(@TempDir Path tempDir) throws Exception {
        ClassLoader parentClassLoader = Thread.currentThread().getContextClassLoader();
        Properties ranges = springWiredValidator.loadSupportedRanges();
        String compatibleVersion = getValidatedRangeBound(ranges, DomibusApiSpiVersionValidator.IAM_SPI_KEY_MIN);

        Path extensionsDir = Files.createDirectories(tempDir.resolve("shared-extensions"));
        buildIamExtensionJar(
                tempDir.resolve("compile-valid-sibling"),
                extensionsDir.resolve("valid-sibling-iam-ext.jar"),
                "ValidSiblingIamExtension",
                compatibleVersion
        );
        buildIamExtensionJar(
                tempDir.resolve("compile-missing-meta"),
                extensionsDir.resolve("missing-meta-iam-ext.jar"),
                "MissingMetadataIamExtension",
                null, "META-INF/ValidSiblingIamExtension/domibus-iam-spi-version.properties"
        );

        try (PluginClassLoader pluginClassLoader = new PluginClassLoader(Set.of(extensionsDir.toFile()), parentClassLoader)) {
            AuthorizationServiceSpi validSiblingSpi = (AuthorizationServiceSpi) pluginClassLoader
                    .loadClass("eu.domibus.ext.test.ValidSiblingIamExtension")
                    .getDeclaredConstructor()
                    .newInstance();
            AuthorizationServiceSpi missingMetadataSpi = (AuthorizationServiceSpi) pluginClassLoader
                    .loadClass("eu.domibus.ext.test.MissingMetadataIamExtension")
                    .getDeclaredConstructor()
                    .newInstance();

            Assertions.assertEquals(compatibleVersion,
                    ((DomibusIamSpiVersionProvider) validSiblingSpi).getDomibusIamSpiVersion());
            Assertions.assertNull(((DomibusIamSpiVersionProvider) missingMetadataSpi).getDomibusIamSpiVersion(),
                    "Extension JAR missing version metadata must not inherit parent Core or sibling JAR metadata");

            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Arrays.asList(validSiblingSpi, missingMetadataSpi),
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
            Assertions.assertTrue(exception.getMessage().contains("missing version information"), exception.getMessage());
            Assertions.assertTrue(exception.getMessage().contains("[MissingMetadataIamExtension]"), exception.getMessage());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "DIRECT,     ,      false",
            "CGLIB,      ,      false",
            "BYTE_BUDDY, ,      false",
            "DIRECT,     5.2.1, true",
            "CGLIB,      5.2.1, true",
            "BYTE_BUDDY, 5.2.1, true",
            "DIRECT,     5.1.0, false",
            "CGLIB,      5.1.0, false",
            "BYTE_BUDDY, 5.1.0, false"
    })
    public void testInheritedIamProviderOwnsMetadata(ProviderInstantiation instantiation, String declaredVersion,
                                                    boolean compatible, @TempDir Path tempDir) throws Exception {
        String resourcePath = declaredVersion == null
                ? "domibus/versions/domibus-iam-spi-version.properties"
                : "domibus/versions/inherited-iam/spi-version.properties";
        ClassLoader parent = DefaultAuthorizationServiceSpiImpl.class.getClassLoader();
        Assertions.assertEquals(declaredVersion == null, parent.getResource(resourcePath) != null,
                "The missing-metadata case must retain the Core superclass resource");
        Path extensionsDir = Files.createDirectories(tempDir.resolve("extensions"));
        buildInheritedExtensionJar(tempDir.resolve("compile"), extensionsDir.resolve("inherited-iam.jar"),
                "InheritedIamExtension", DefaultAuthorizationServiceSpiImpl.class, "super(null);",
                resourcePath, "domibus.iam.spi.version", declaredVersion);
        try (PluginClassLoader loader = new PluginClassLoader(Set.of(extensionsDir.toFile()), parent)) {
            Class<?> implementation = loader.loadClass("eu.domibus.ext.test.InheritedIamExtension");
            Assertions.assertSame(loader, implementation.getClassLoader());
            AuthorizationServiceSpi provider = (AuthorizationServiceSpi) instantiation.create(implementation);
            Assertions.assertEquals(declaredVersion, ((DomibusIamSpiVersionProvider) provider).getDomibusIamSpiVersion(),
                    "Metadata belongs to the external implementation, not its Core superclass");
            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(), Collections.emptyList(), Collections.singletonList(provider),
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), versionComparator, pluginApiVersionReader);
            assertInheritedProviderValidation(validator, declaredVersion, compatible, "domibus-iam-spi");
        }
    }

    @ParameterizedTest
    @CsvSource({
            "DIRECT,     ,      false",
            "CGLIB,      ,      false",
            "BYTE_BUDDY, ,      false",
            "DIRECT,     5.2.1, true",
            "CGLIB,      5.2.1, true",
            "BYTE_BUDDY, 5.2.1, true",
            "DIRECT,     5.1.0, false",
            "CGLIB,      5.1.0, false",
            "BYTE_BUDDY, 5.1.0, false"
    })
    public void testInheritedConfigProviderOwnsMetadata(ProviderInstantiation instantiation, String declaredVersion,
                                                       boolean compatible, @TempDir Path tempDir) throws Exception {
        String resourcePath = declaredVersion == null
                ? "domibus/versions/domibus-configuration-spi-version.properties"
                : "domibus/versions/inherited-config/spi-version.properties";
        ClassLoader parent = DomibusConfigurationProviderFileSystem.class.getClassLoader();
        Assertions.assertEquals(declaredVersion == null, parent.getResource(resourcePath) != null,
                "The missing-metadata case must retain the Core superclass resource");
        Path jar = tempDir.resolve("inherited-config.jar");
        buildInheritedExtensionJar(tempDir.resolve("compile"), jar,
                "InheritedConfigExtension", DomibusConfigurationProviderFileSystem.class, "super();",
                resourcePath, "domibus.configuration.spi.version", declaredVersion);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, parent)) {
            Class<?> implementation = loader.loadClass("eu.domibus.ext.test.InheritedConfigExtension");
            Assertions.assertSame(loader, implementation.getClassLoader());
            DomibusConfigurationManagerSpi provider = (DomibusConfigurationManagerSpi) instantiation.create(implementation);
            Assertions.assertEquals(declaredVersion, ((DomibusConfigurationSpiVersionProvider) provider).getDomibusConfigurationSpiVersion(),
                    "Metadata belongs to the external implementation, not its Core superclass");
            DomibusApiSpiVersionValidator validator = new DomibusApiSpiVersionValidator(
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.singletonList(provider),
                    Collections.emptyList(), Collections.emptyList(), versionComparator, pluginApiVersionReader);
            assertInheritedProviderValidation(validator, declaredVersion, compatible, "domibus-configuration-spi");
        }
    }

    private void assertInheritedProviderValidation(DomibusApiSpiVersionValidator validator, String declaredVersion,
                                                   boolean compatible, String contract) {
        if (compatible) {
            Assertions.assertDoesNotThrow(validator::validateApiAndSpiVersions);
            return;
        }
        DomibusApiSpiVersionException exception = Assertions.assertThrows(DomibusApiSpiVersionException.class,
                validator::validateApiAndSpiVersions);
        Assertions.assertTrue(exception.getMessage().contains(contract), exception.getMessage());
        String expectedDetail = declaredVersion == null ? "missing version information" : "version [" + declaredVersion + "]";
        Assertions.assertTrue(exception.getMessage().contains(expectedDetail), exception.getMessage());
    }

    private void buildInheritedExtensionJar(Path workDir, Path jar, String simpleClassName, Class<?> baseClass,
                                            String superConstructor, String resourcePath, String propertyName,
                                            String declaredVersion) throws IOException {
        String getter = DomibusIamSpiVersionProvider.class.isAssignableFrom(baseClass)
                ? "getDomibusIamSpiVersion" : "getDomibusConfigurationSpiVersion";
        String source = "package eu.domibus.ext.test;\n"
                + "public class " + simpleClassName + " extends " + baseClass.getName() + " {\n"
                + " public " + simpleClassName + "() { " + superConstructor + " }\n"
                + " @Override public String " + getter + "() { return readVersionProperty(\"" + resourcePath
                + "\", \"" + propertyName + "\"); }\n}\n";
        Map<String, String> resources = declaredVersion == null ? Collections.emptyMap()
                : Collections.singletonMap(resourcePath, propertyName + "=" + declaredVersion + "\n");
        compileAndPackageJar(workDir, jar, "eu/domibus/ext/test/" + simpleClassName + ".java", source, resources);
    }

    enum ProviderInstantiation {
        DIRECT {
            @Override Object create(Class<?> implementation) throws Exception {
                return implementation.getDeclaredConstructor().newInstance();
            }
        },
        CGLIB {
            @Override Object create(Class<?> implementation) {
                Enhancer enhancer = new Enhancer();
                enhancer.setSuperclass(implementation);
                enhancer.setClassLoader(implementation.getClassLoader());
                enhancer.setCallback(NoOp.INSTANCE);
                Object proxy = enhancer.create();
                assertGeneratedSubclass(proxy, implementation);
                return proxy;
            }
        },
        BYTE_BUDDY {
            @Override Object create(Class<?> implementation) throws Exception {
                Object proxy = new ByteBuddy().subclass(implementation).make()
                        .load(implementation.getClassLoader(), ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded().getDeclaredConstructor().newInstance();
                assertGeneratedSubclass(proxy, implementation);
                return proxy;
            }
        };

        abstract Object create(Class<?> implementation) throws Exception;

        void assertGeneratedSubclass(Object proxy, Class<?> implementation) {
            Assertions.assertSame(implementation, proxy.getClass().getSuperclass());
            Assertions.assertNull(proxy.getClass().getResource(proxy.getClass().getSimpleName() + ".class"),
                    "The proxy must have no class resource so lookup reaches its concrete implementation");
        }
    }

    private String selectIncompatibleExtensionVersion(String maxBound) {
        if (StringUtils.containsIgnoreCase(maxBound, "JEE10")) {
            return "5.2.2-JEE8";
        }
        if (StringUtils.containsIgnoreCase(maxBound, "JEE8")) {
            return "5.2.2-JEE10";
        }
        return "5.1.0";
    }

    private void buildIamExtensionJar(Path workDir, Path jarPath, String simpleClassName, String declaredIamSpiVersion) throws IOException {
        buildIamExtensionJar(workDir, jarPath, simpleClassName, declaredIamSpiVersion,
                "META-INF/" + simpleClassName + "/domibus-iam-spi-version.properties");
    }

    private void buildIamExtensionJar(Path workDir, Path jarPath, String simpleClassName, String declaredIamSpiVersion,
                                      String resourcePath) throws IOException {
        Map<String, String> resources = declaredIamSpiVersion == null ? Collections.emptyMap()
                : Collections.singletonMap(resourcePath, "domibus.iam.spi.version=" + declaredIamSpiVersion + "\n");
        buildIamExtensionJarWithResources(workDir, jarPath, simpleClassName, resourcePath, resources);
    }

    private void buildIamExtensionJarWithResources(Path workDir, Path jarPath, String simpleClassName,
                                                   String resourcePath, Map<String, String> resources) throws IOException {
        // Shared paths exercise the actual SPI default getter.
        String versionGetter = resourcePath.equals("domibus/versions/domibus-iam-spi-version.properties")
                ? "" : "    @Override public String getDomibusIamSpiVersion() { return readVersionProperty(\"" + resourcePath + "\", \"domibus.iam.spi.version\"); }\n";
        String source = "package eu.domibus.ext.test;\n"
                + "import eu.domibus.core.crypto.spi.AuthorizationServiceSpi;\n"
                + "import eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider;\n"
                + "import eu.domibus.core.crypto.spi.PullRequestPmodeData;\n"
                + "import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;\n"
                + "import eu.domibus.ext.domain.PullRequestDTO;\n"
                + "import eu.domibus.ext.domain.SecurityProfileDTO;\n"
                + "import eu.domibus.ext.domain.UserMessageDTO;\n"
                + "import java.security.cert.X509Certificate;\n"
                + "import java.util.List;\n"
                + "public class " + simpleClassName + " implements AuthorizationServiceSpi, DomibusIamSpiVersionProvider {\n"
                + versionGetter
                + "    @Override public void authorize(List<X509Certificate> chain, X509Certificate cert, UserMessageDTO msg, SecurityProfileDTO profile, UserMessagePmodeData pmode) {}\n"
                + "    @Override public void authorize(List<X509Certificate> chain, X509Certificate cert, PullRequestDTO req, SecurityProfileDTO profile, PullRequestPmodeData pmode) {}\n"
                + "    @Override public String getIdentifier() { return \"" + simpleClassName + "\"; }\n"
                + "}\n";
        compileAndPackageJar(workDir, jarPath, "eu/domibus/ext/test/" + simpleClassName + ".java", source, resources);
    }

    private void buildConfigExtensionJar(Path workDir, Path jarPath, String simpleClassName, String declaredConfigSpiVersion) throws IOException {
        buildConfigExtensionJar(workDir, jarPath, simpleClassName, declaredConfigSpiVersion,
                "META-INF/" + simpleClassName + "/domibus-configuration-spi-version.properties");
    }

    private void buildConfigExtensionJar(Path workDir, Path jarPath, String simpleClassName, String declaredConfigSpiVersion,
                                         String resourcePath) throws IOException {
        Map<String, String> resources = declaredConfigSpiVersion == null ? Collections.emptyMap()
                : Collections.singletonMap(resourcePath, "domibus.configuration.spi.version=" + declaredConfigSpiVersion + "\n");
        buildConfigExtensionJarWithResources(workDir, jarPath, simpleClassName, resourcePath, resources);
    }

    private void buildConfigExtensionJarWithResources(Path workDir, Path jarPath, String simpleClassName,
                                                   String resourcePath, Map<String, String> resources) throws IOException {
        // Shared paths exercise the actual SPI default getter.
        String versionGetter = resourcePath.equals("domibus/versions/domibus-configuration-spi-version.properties")
                ? "" : "    @Override public String getDomibusConfigurationSpiVersion() { return readVersionProperty(\"" + resourcePath + "\", \"domibus.configuration.spi.version\"); }\n";
        String source = "package eu.domibus.ext.test;\n"
                + "import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;\n"
                + "import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider;\n"
                + "import eu.domibus.configuration.spi.DomibusResource;\n"
                + "import eu.domibus.configuration.spi.SearchStrategy;\n"
                + "import java.util.Collections;\n"
                + "import java.util.List;\n"
                + "public class " + simpleClassName + " implements DomibusConfigurationManagerSpi, DomibusConfigurationSpiVersionProvider {\n"
                + versionGetter
                + "    @Override public String getName() { return \"" + simpleClassName + "\"; }\n"
                + "    @Override public void initialize() {}\n"
                + "    @Override public DomibusResource getResource(String location, String description) { return null; }\n"
                + "    @Override public boolean exists(String location) { return false; }\n"
                + "    @Override public void storeResource(DomibusResource resource) {}\n"
                + "    @Override public void deleteResource(DomibusResource resource) {}\n"
                + "    @Override public void backupResource(DomibusResource resource, String location) {}\n"
                + "    @Override public List<String> getDomains() { return Collections.emptyList(); }\n"
                + "    @Override public List<DomibusResource> findFiles(String parent, String pattern, SearchStrategy strategy, List<String> exclude, String desc) { return Collections.emptyList(); }\n"
                + "}\n";
        compileAndPackageJar(workDir, jarPath, "eu/domibus/ext/test/" + simpleClassName + ".java", source, resources);
    }

    private void compileAndPackageJar(Path workDir,
                                      Path jarPath,
                                      String relativeJavaPath,
                                      String javaSource,
                                      Map<String, String> textResources) throws IOException {
        Path srcDir = Files.createDirectories(workDir.resolve("src"));
        Path classesDir = Files.createDirectories(workDir.resolve("classes"));
        Path sourceFile = srcDir.resolve(relativeJavaPath);
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, javaSource, StandardCharsets.UTF_8);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assertions.assertNotNull(compiler, "JDK JavaCompiler must be available for JAR extension test packaging");
        ByteArrayOutputStream compilerOutput = new ByteArrayOutputStream();
        int exitCode = compiler.run(
                null,
                compilerOutput,
                compilerOutput,
                "-classpath", System.getProperty("java.class.path"),
                "-d", classesDir.toString(),
                sourceFile.toString()
        );
        Assertions.assertEquals(0, exitCode,
                "Failed compiling test extension source: " + compilerOutput.toString(StandardCharsets.UTF_8));

        try (JarOutputStream jarOut = new JarOutputStream(Files.newOutputStream(jarPath));
             Stream<Path> compiledPaths = Files.walk(classesDir)) {
            for (Path compiledFile : compiledPaths.filter(Files::isRegularFile).toList()) {
                String entryName = classesDir.relativize(compiledFile).toString().replace('\\', '/');
                jarOut.putNextEntry(new JarEntry(entryName));
                Files.copy(compiledFile, jarOut);
                jarOut.closeEntry();
            }
            for (Map.Entry<String, String> resource : textResources.entrySet()) {
                jarOut.putNextEntry(new JarEntry(resource.getKey()));
                jarOut.write(resource.getValue().getBytes(StandardCharsets.UTF_8));
                jarOut.closeEntry();
            }
        }
    }

    private void assertValidContractRange(Properties ranges, String minKey, String maxKey, String expectedMaxVersion) {
        String minBound = getValidatedRangeBound(ranges, minKey);
        String maxBound = getValidatedRangeBound(ranges, maxKey);
        Assertions.assertEquals("5.2.1", minBound, "Unexpected minimum supported bound for [" + minKey + "]");
        Assertions.assertEquals(expectedMaxVersion, maxBound, "Maximum supported bound for [" + maxKey + "] must match Maven Artifact-Version");
    }

    private String getValidatedRangeBound(Properties ranges, String key) {
        String value = ranges.getProperty(key);
        Assertions.assertTrue(StringUtils.isNotBlank(value), "Range property [" + key + "] must not be blank");
        Assertions.assertFalse(value.contains("${"),
                "Range property [" + key + "] contains unresolved Maven placeholder: [" + value + "]");
        return value;
    }

    private Map<String, DomibusApiSpiVersionValidator> createValidatorsWithRange(String declaredVersion, String minVersion, String maxVersion) {
        PluginApiVersionReader customRangeReader = Mockito.mock(PluginApiVersionReader.class);
        String rangeProps = DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MIN + "=" + minVersion + "\n"
                + DomibusApiSpiVersionValidator.PLUGIN_API_KEY_MAX + "=" + maxVersion + "\n"
                + DomibusApiSpiVersionValidator.IAM_SPI_KEY_MIN + "=" + minVersion + "\n"
                + DomibusApiSpiVersionValidator.IAM_SPI_KEY_MAX + "=" + maxVersion + "\n"
                + DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MIN + "=" + minVersion + "\n"
                + DomibusApiSpiVersionValidator.CONFIG_SPI_KEY_MAX + "=" + maxVersion + "\n"
                + DomibusApiSpiVersionValidator.MSH_SPI_KEY_MIN + "=" + minVersion + "\n"
                + DomibusApiSpiVersionValidator.MSH_SPI_KEY_MAX + "=" + maxVersion + "\n";
        Mockito.when(customRangeReader.getResourceAsStream(DomibusApiSpiVersionValidator.RANGES_RESOURCE))
                .thenAnswer(invocation -> new ByteArrayInputStream(rangeProps.getBytes(StandardCharsets.UTF_8)));

        // Isolate each provider: validation stops at the first failure, including within the same SPI contract.
        Map<String, DomibusApiSpiVersionValidator> validators = new LinkedHashMap<>();
        validators.put("PLUGIN_API", new DomibusApiSpiVersionValidator(
                Collections.singletonList(createMockPluginConnector("restPlugin", declaredVersion)),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                versionComparator, customRangeReader));
        validators.put("IAM_SPI crypto", new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.singletonList(mockIamCryptoSpi(declaredVersion)),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                versionComparator, customRangeReader));
        validators.put("IAM_SPI authorization", new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.singletonList(mockIamAuthSpi(declaredVersion)),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                versionComparator, customRangeReader));
        validators.put("CONFIG_SPI", new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.singletonList(mockConfigSpi(declaredVersion)),
                Collections.emptyList(), Collections.emptyList(), versionComparator, customRangeReader));
        validators.put("MSH_SPI message validator", new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.singletonList(mockUserMessageValidatorSpi(declaredVersion)), Collections.emptyList(), versionComparator, customRangeReader));
        validators.put("MSH_SPI payload manager", new DomibusApiSpiVersionValidator(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.singletonList(mockPayloadManagerSpi(declaredVersion)), versionComparator, customRangeReader));
        return validators;
    }

    private static BackendConnector<?, ?> createMockPluginConnector(String pluginName, String declaredVersion) {
        DomibusPluginApiVersionProvider provider = Mockito.mock(
                DomibusPluginApiVersionProvider.class,
                Mockito.withSettings().extraInterfaces(BackendConnector.class)
        );
        BackendConnector<?, ?> connector = (BackendConnector<?, ?>) provider;
        Mockito.when(connector.getName()).thenReturn(pluginName);
        Mockito.when(provider.getDomibusPluginApiVersion()).thenReturn(declaredVersion);
        return connector;
    }

    private DomainCryptoServiceSpi mockIamCryptoSpi(String declaredVersion) {
        DomainCryptoServiceSpi spi = Mockito.mock(
                DomainCryptoServiceSpi.class,
                Mockito.withSettings().extraInterfaces(DomibusIamSpiVersionProvider.class)
        );
        Mockito.when(((DomibusIamSpiVersionProvider) spi).getDomibusIamSpiVersion()).thenReturn(declaredVersion);
        return spi;
    }

    private AuthorizationServiceSpi mockIamAuthSpi(String declaredVersion) {
        AuthorizationServiceSpi spi = Mockito.mock(
                AuthorizationServiceSpi.class,
                Mockito.withSettings().extraInterfaces(DomibusIamSpiVersionProvider.class)
        );
        Mockito.when(((DomibusIamSpiVersionProvider) spi).getDomibusIamSpiVersion()).thenReturn(declaredVersion);
        return spi;
    }

    private DomibusConfigurationManagerSpi mockConfigSpi(String declaredVersion) {
        DomibusConfigurationManagerSpi spi = Mockito.mock(
                DomibusConfigurationManagerSpi.class,
                Mockito.withSettings().extraInterfaces(DomibusConfigurationSpiVersionProvider.class)
        );
        Mockito.when(((DomibusConfigurationSpiVersionProvider) spi).getDomibusConfigurationSpiVersion()).thenReturn(declaredVersion);
        return spi;
    }

    private UserMessageValidatorSpiService mockUserMessageValidatorSpi(String declaredVersion) {
        UserMessageValidatorSpiService spi = Mockito.mock(
                UserMessageValidatorSpiService.class,
                Mockito.withSettings().extraInterfaces(DomibusMshSpiVersionProvider.class)
        );
        Mockito.when(((DomibusMshSpiVersionProvider) spi).getDomibusMshSpiVersion()).thenReturn(declaredVersion);
        return spi;
    }

    private DomibusPayloadManagerSpi mockPayloadManagerSpi(String declaredVersion) {
        DomibusPayloadManagerSpi spi = Mockito.mock(
                DomibusPayloadManagerSpi.class,
                Mockito.withSettings().extraInterfaces(DomibusMshSpiVersionProvider.class)
        );
        Mockito.when(((DomibusMshSpiVersionProvider) spi).getDomibusMshSpiVersion()).thenReturn(declaredVersion);
        return spi;
    }
}
