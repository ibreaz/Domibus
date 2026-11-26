package eu.domibus.core.plugin.validation;

import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionMetadataException;
import eu.domibus.configuration.spi.DomibusConfigurationSpiVersionProvider;
import eu.domibus.core.crypto.spi.AuthorizationServiceSpi;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomibusIamSpiVersionProvider;
import eu.domibus.core.spi.DomibusMshSpiVersionProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.util.WarningUtil;
import eu.domibus.ext.domain.DomibusVersionMetadataException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.DomibusPluginApiVersionProvider;
import eu.domibus.plugin.PluginApiVersionReader;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;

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

    public static final String RANGES_RESOURCE = "domibus/versions/domibus-supported-api-ranges.properties";

    public static final String PLUGIN_API_KEY_MIN = "domibus-plugin-api.supported.min";
    public static final String PLUGIN_API_KEY_MAX = "domibus-plugin-api.supported.max";

    public static final String IAM_SPI_KEY_MIN = "domibus-iam-spi.supported.min";
    public static final String IAM_SPI_KEY_MAX = "domibus-iam-spi.supported.max";

    public static final String CONFIG_SPI_KEY_MIN = "domibus-configuration-spi.supported.min";
    public static final String CONFIG_SPI_KEY_MAX = "domibus-configuration-spi.supported.max";

    public static final String MSH_SPI_KEY_MIN = "domibus-msh-spi.supported.min";
    public static final String MSH_SPI_KEY_MAX = "domibus-msh-spi.supported.max";

    private final List<BackendConnector<?, ?>> backendConnectors;
    private final List<DomainCryptoServiceSpi> iamProviders;
    private final List<AuthorizationServiceSpi> authProviders;
    private final List<DomibusConfigurationManagerSpi> configProviders;
    private final List<UserMessageValidatorSpiService> mshProviders;
    private final List<DomibusPayloadManagerSpi> payloadProviders;
    private final DomibusVersionComparator versionComparator;
    private final PluginApiVersionReader pluginApiVersionReader;

    /**
     * Constructs a new {@code DomibusApiSpiVersionValidator} with injected lists of connectors and SPI implementations.
     *
     * @param backendConnectors      all registered backend plugin connectors
     * @param iamProviders           all registered IAM Crypto SPI implementations
     * @param authProviders          all registered IAM Authorization SPI implementations
     * @param configProviders        all registered configuration SPI implementations
     * @param mshProviders           all registered MSH UserMessage validator SPI implementations
     * @param payloadProviders       all registered MSH Payload manager SPI implementations
     * @param versionComparator      the comparator used to validate version semantic bounds
     * @param pluginApiVersionReader the injected version reader component for classpath resources
     */
    public DomibusApiSpiVersionValidator(List<BackendConnector<?, ?>> backendConnectors,
                                         List<DomainCryptoServiceSpi> iamProviders,
                                         List<AuthorizationServiceSpi> authProviders,
                                         List<DomibusConfigurationManagerSpi> configProviders,
                                         List<UserMessageValidatorSpiService> mshProviders,
                                         List<DomibusPayloadManagerSpi> payloadProviders,
                                         DomibusVersionComparator versionComparator,
                                         PluginApiVersionReader pluginApiVersionReader) {
        this.backendConnectors = backendConnectors;
        this.iamProviders = iamProviders;
        this.authProviders = authProviders;
        this.configProviders = configProviders;
        this.mshProviders = mshProviders;
        this.payloadProviders = payloadProviders;
        this.versionComparator = versionComparator;
        this.pluginApiVersionReader = pluginApiVersionReader;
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
        InputStream is = pluginApiVersionReader.getResourceAsStream(RANGES_RESOURCE);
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
     * Validates that all deployed plugins implement {@link DomibusPluginApiVersionProvider}
     * and their declared API versions are compatible with the supported ranges.
     *
     * @param ranges properties object containing supported version ranges
     * @throws DomibusApiSpiVersionException if validation fails or a plugin is missing the required provider
     */
    protected void validatePluginApiVersions(Properties ranges) {
        validateComponentList(backendConnectors, DomibusPluginApiVersionProvider.class, "domibus-plugin-api",
                ranges.getProperty(PLUGIN_API_KEY_MIN), ranges.getProperty(PLUGIN_API_KEY_MAX),
                c -> ((DomibusPluginApiVersionProvider) c).getDomibusPluginApiVersion());
    }

    protected void validateIamSpiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(IAM_SPI_KEY_MIN);
        String maxVersion = ranges.getProperty(IAM_SPI_KEY_MAX);
        validateComponentList(iamProviders, DomibusIamSpiVersionProvider.class, "domibus-iam-spi", minVersion, maxVersion, c -> ((DomibusIamSpiVersionProvider) c).getDomibusIamSpiVersion());
        validateComponentList(authProviders, DomibusIamSpiVersionProvider.class, "domibus-iam-spi", minVersion, maxVersion, c -> ((DomibusIamSpiVersionProvider) c).getDomibusIamSpiVersion());
    }

    protected void validateConfigurationSpiVersions(Properties ranges) {
        validateComponentList(configProviders, DomibusConfigurationSpiVersionProvider.class, "domibus-configuration-spi",
                ranges.getProperty(CONFIG_SPI_KEY_MIN), ranges.getProperty(CONFIG_SPI_KEY_MAX),
                c -> ((DomibusConfigurationSpiVersionProvider) c).getDomibusConfigurationSpiVersion());
    }

    protected void validateMshSpiVersions(Properties ranges) {
        String minVersion = ranges.getProperty(MSH_SPI_KEY_MIN);
        String maxVersion = ranges.getProperty(MSH_SPI_KEY_MAX);
        validateComponentList(mshProviders, DomibusMshSpiVersionProvider.class, "domibus-msh-spi", minVersion, maxVersion, c -> ((DomibusMshSpiVersionProvider) c).getDomibusMshSpiVersion());
        validateComponentList(payloadProviders, DomibusMshSpiVersionProvider.class, "domibus-msh-spi", minVersion, maxVersion, c -> ((DomibusMshSpiVersionProvider) c).getDomibusMshSpiVersion());
    }

    private void validateComponentList(List<?> components, Class<?> expectedInterface, String contractName, String minVersion, String maxVersion, Function<Object, String> versionExtractor) {
        if (components == null) {
            return;
        }
        for (Object component : components) {
            String name = getComponentName(component);
            if (!expectedInterface.isInstance(component)) {
                String warningMsg = String.format("Component [%s] does not implement %s. Version compatibility cannot be validated.", name, expectedInterface.getSimpleName());
                LOG.warn(WarningUtil.warnOutput(warningMsg));
                continue;
            }
            String declaredVersion;
            try {
                declaredVersion = versionExtractor.apply(component);
            } catch (DomibusVersionMetadataException | DomibusConfigurationSpiVersionMetadataException e) {
                String message = "Compatibility validation failed. Component [" + name + "] has invalid ["
                        + contractName + "] version metadata: " + e.getMessage();
                LOG.error(message, e);
                throw new DomibusApiSpiVersionException(message, e);
            }
            validateVersion(contractName, name, declaredVersion, minVersion, maxVersion);
        }
    }

    private String getComponentName(Object component) {
        if (component instanceof BackendConnector) {
            String connectorName = ((BackendConnector<?, ?>) component).getName();
            if (StringUtils.isNotBlank(connectorName)) {
                return connectorName;
            }
        }
        return component.getClass().getSimpleName();
    }

    /**
     * Performs range checking on a specific component declared version.
     *
     * @param apiName         the name of the contract API/SPI to validate (e.g. domibus-plugin-api)
     * @param componentName   the name of the component class or plugin registration
     * @param declaredVersion the declared version version string
     * @param minVersion      the minimum supported version string
     * @param maxVersion      the maximum supported version string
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
