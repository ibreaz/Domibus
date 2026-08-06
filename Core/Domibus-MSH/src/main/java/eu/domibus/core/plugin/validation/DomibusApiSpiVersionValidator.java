package eu.domibus.core.plugin.validation;

import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider;
import eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider;
import eu.domibus.core.spi.DomibusMshSpiVersionProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.DomibusPluginApiVersionProvider;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;

/**
 * Startup validator that discovers all deployed plugins and SPI implementations,
 * reads their declared Maven API/SPI versions, and validates them against the supported
 * version ranges defined in domibus-supported-api-ranges.properties.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Component
public class DomibusApiSpiVersionValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusApiSpiVersionValidator.class);

    public static final String RANGES_RESOURCE = "domibus-supported-api-ranges.properties";

    public static final String PLUGIN_API_KEY_MIN = "domibus-plugin-api.supported.min";
    public static final String PLUGIN_API_KEY_MAX = "domibus-plugin-api.supported.max";

    public static final String IAM_SPI_KEY_MIN = "domibus-iam-spi.supported.min";
    public static final String IAM_SPI_KEY_MAX = "domibus-iam-spi.supported.max";

    public static final String CONFIG_SPI_KEY_MIN = "domibus-configuration-spi.supported.min";
    public static final String CONFIG_SPI_KEY_MAX = "domibus-configuration-spi.supported.max";

    public static final String MSH_SPI_KEY_MIN = "domibus-msh-spi.supported.min";
    public static final String MSH_SPI_KEY_MAX = "domibus-msh-spi.supported.max";

    private final List<BackendConnector<?, ?>> backendConnectors;
    private final List<DomibusIamSpiVersionProvider> iamProviders;
    private final List<DomibusConfigurationSpiVersionProvider> configProviders;
    private final List<DomibusMshSpiVersionProvider> mshProviders;
    private final DomibusVersionComparator versionComparator;

    /**
     * Constructs a new {@code DomibusApiSpiVersionValidator} with injected lists of connectors and providers.
     *
     * @param backendConnectors all registered backend plugin connectors
     * @param iamProviders all registered IAM SPI version providers
     * @param configProviders all registered configuration SPI version providers
     * @param mshProviders all registered MSH SPI version providers
     * @param versionComparator the comparator used to validate version semantic bounds
     */
    public DomibusApiSpiVersionValidator(List<BackendConnector<?, ?>> backendConnectors,
                                         List<DomibusIamSpiVersionProvider> iamProviders,
                                         List<DomibusConfigurationSpiVersionProvider> configProviders,
                                         List<DomibusMshSpiVersionProvider> mshProviders,
                                         DomibusVersionComparator versionComparator) {
        this.backendConnectors = backendConnectors;
        this.iamProviders = iamProviders;
        this.configProviders = configProviders;
        this.mshProviders = mshProviders;
        this.versionComparator = versionComparator;
    }

    /**
     * Executes the compatibility validation for all registered plugins and SPI implementations.
     * Evaluates their declared Maven version against supported ranges defined in the configuration.
     *
     * @throws DomibusApiSpiVersionException if any component is incompatible, missing version metadata,
     *                                       or if configuration fails to load.
     */
    public void validateApiAndSpiVersions() {
        LOG.info("Starting API and SPI module compatibility validation...");

        Properties supportedRanges = loadSupportedRanges();

        validatePluginApiVersions(supportedRanges);
        validateIamSpiVersions(supportedRanges);
        validateConfigurationSpiVersions(supportedRanges);
        validateMshSpiVersions(supportedRanges);

        LOG.info("API and SPI module compatibility validation completed successfully.");
    }

    /**
     * Loads the supported API/SPI version ranges from the classpath properties file.
     * It attempts to locate the resource using the Thread Context ClassLoader first,
     * falling back to the ClassLoader of this validator class if necessary.
     *
     * @return a {@link Properties} instance containing the defined version ranges.
     * @throws DomibusApiSpiVersionException if the resource is missing or fails to load.
     */
    protected Properties loadSupportedRanges() {
        InputStream is = getResourceAsStream(RANGES_RESOURCE);
        if (is == null) {
            throw new DomibusApiSpiVersionException("Supported API/SPI ranges configuration file [" + RANGES_RESOURCE + "] not found on classpath.");
        }

        Properties properties = new Properties();
        try (InputStream autoCloseableStream = is) {
            properties.load(autoCloseableStream);
        } catch (Exception e) {
            throw new DomibusApiSpiVersionException("Failed to load supported API/SPI ranges configuration file [" + RANGES_RESOURCE + "]", e);
        }
        return properties;
    }

    /**
     * Retrieves an input stream for a resource on the classpath using classloaders.
     *
     * @param resourceName the name of the resource to locate
     * @return the {@link InputStream} for the resource, or {@code null} if not found
     */
    private InputStream getResourceAsStream(String resourceName) {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        if (contextClassLoader != null) {
            InputStream is = contextClassLoader.getResourceAsStream(resourceName);
            if (is != null) {
                return is;
            }
        }
        return DomibusApiSpiVersionValidator.class.getClassLoader().getResourceAsStream(resourceName);
    }

    /**
     * Validates that all deployed plugins implement {@link DomibusPluginApiVersionProvider}
     * and their declared API versions are compatible with the supported ranges.
     *
     * @param ranges properties object containing supported version ranges
     * @throws DomibusApiSpiVersionException if validation fails or a plugin is missing the required provider
     */
    protected void validatePluginApiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(PLUGIN_API_KEY_MIN);
        String maxVersion = ranges.getProperty(PLUGIN_API_KEY_MAX);

        for (BackendConnector<?, ?> connector : backendConnectors) {
            String name = connector.getName() != null ? connector.getName() : connector.getClass().getSimpleName();

            if (!(connector instanceof DomibusPluginApiVersionProvider)) {
                String errorMsg = String.format("Compatibility validation failed. Component [%s] does not implement DomibusPluginApiVersionProvider.", name);
                LOG.error(errorMsg);
                throw new DomibusApiSpiVersionException(errorMsg);
            }

            DomibusPluginApiVersionProvider provider = (DomibusPluginApiVersionProvider) connector;
            String declaredVersion = provider.getDomibusPluginApiVersion();
            validateVersion("domibus-plugin-api", name, declaredVersion, minVersion, maxVersion);
        }
    }

    /**
     * Validates that all registered IAM SPI version providers are compatible with supported ranges.
     *
     * @param ranges properties object containing supported version ranges
     * @throws DomibusApiSpiVersionException if validation fails
     */
    protected void validateIamSpiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(IAM_SPI_KEY_MIN);
        String maxVersion = ranges.getProperty(IAM_SPI_KEY_MAX);

        for (DomibusIamSpiVersionProvider provider : iamProviders) {
            String name = provider.getClass().getSimpleName();
            String declaredVersion = provider.getDomibusIamSpiVersion();
            validateVersion("domibus-iam-spi", name, declaredVersion, minVersion, maxVersion);
        }
    }

    /**
     * Validates that all registered Configuration SPI version providers are compatible with supported ranges.
     *
     * @param ranges properties object containing supported version ranges
     * @throws DomibusApiSpiVersionException if validation fails
     */
    protected void validateConfigurationSpiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(CONFIG_SPI_KEY_MIN);
        String maxVersion = ranges.getProperty(CONFIG_SPI_KEY_MAX);

        for (DomibusConfigurationSpiVersionProvider provider : configProviders) {
            String name = provider.getClass().getSimpleName();
            String declaredVersion = provider.getDomibusConfigurationSpiVersion();
            validateVersion("domibus-configuration-spi", name, declaredVersion, minVersion, maxVersion);
        }
    }

    /**
     * Validates that all registered MSH SPI version providers are compatible with supported ranges.
     *
     * @param ranges properties object containing supported version ranges
     * @throws DomibusApiSpiVersionException if validation fails
     */
    protected void validateMshSpiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(MSH_SPI_KEY_MIN);
        String maxVersion = ranges.getProperty(MSH_SPI_KEY_MAX);

        for (DomibusMshSpiVersionProvider provider : mshProviders) {
            String name = provider.getClass().getSimpleName();
            String declaredVersion = provider.getDomibusMshSpiVersion();
            validateVersion("domibus-msh-spi", name, declaredVersion, minVersion, maxVersion);
        }
    }

    /**
     * Performs range checking on a specific component declared version.
     *
     * @param apiName the name of the contract API/SPI to validate (e.g. domibus-plugin-api)
     * @param componentName the name of the component class or plugin registration
     * @param declaredVersion the declared version version string
     * @param minVersion the minimum supported version string
     * @param maxVersion the maximum supported version string
     * @throws DomibusApiSpiVersionException if the version is blank or falls outside the supported range
     */
    private void validateVersion(String apiName, String componentName, String declaredVersion, String minVersion, String maxVersion) {
        if (StringUtils.isBlank(declaredVersion)) {
            String errorMsg = String.format("Compatibility validation failed. Component [%s] missing version information for [%s].", componentName, apiName);
            LOG.error(errorMsg);
            throw new DomibusApiSpiVersionException(errorMsg);
        }

        if (!versionComparator.isWithinRange(declaredVersion, minVersion, maxVersion)) {
            String errorMsg = String.format(
                    "Compatibility validation failed. Component [%s] declares %s version [%s], but running Domibus [%s] supports %s versions [%s, %s]. Please deploy a compatible version.",
                    componentName, apiName, declaredVersion, maxVersion, apiName, minVersion, maxVersion
            );
            LOG.error(errorMsg);
            throw new DomibusApiSpiVersionException(errorMsg);
        }

        LOG.info("Component [{}] declared {} version [{}] is compatible with supported range [{}, {}].",
                componentName, apiName, declaredVersion, minVersion, maxVersion);
    }
}
