package eu.domibus.plugin;

import eu.domibus.api.diagnostics.VersionInfo;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * @author Ion Perpegel
 * @since 5.2.2
 * <p>
 * Loads version metadata from the artifact containing the backend connector implementation.
 */
@Service
public class BackendConnectorVersionService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(BackendConnectorVersionService.class);
    private static final Pattern ARTIFACT_WITH_VERSION_PATTERN = Pattern.compile("^(.*?)-(\\d[\\w.-]*)$");

    static final String VERSION_PROPERTIES_PATH = "config/version.properties";

    public VersionInfo getVersionInfo(Class<?> connectorClass, String pluginName) {
        Properties versionProperties = loadVersionProperties(connectorClass);
        VersionInfo explicitVersionInfo = buildVersionInfoFromProperties(versionProperties, pluginName);

        if (hasExplicitVersionInfo(versionProperties)) {
            LOG.debug("Using explicit version metadata for connector [{}]", connectorClass.getName());
            return explicitVersionInfo;
        }

        LOG.debug("Explicit version metadata not available for connector [{}]; using fallback resolution", connectorClass.getName());
        return getFallbackVersionInfo(connectorClass, pluginName);
    }

    protected VersionInfo getFallbackVersionInfo(Class<?> connectorClass, String pluginName) {
        Path artifactLocation = resolveCodeSourceLocation(connectorClass);
        if (artifactLocation == null) {
            LOG.warn("No artifact location available for connector [{}]; falling back to plugin name [{}]", connectorClass.getName(), pluginName);
            return buildPluginNameOnlyVersionInfo(pluginName);
        }

        FallbackArtifactInfo fallbackArtifactInfo = extractFallbackArtifactInfo(artifactLocation, pluginName);
        LOG.debug("Using fallback version info for connector [{}] from artifact location [{}]: artifactName=[{}], artifactVersion=[{}]",
                connectorClass.getName(), artifactLocation, fallbackArtifactInfo.artifactName, fallbackArtifactInfo.artifactVersion);
        return new VersionInfo(
                fallbackArtifactInfo.artifactName,
                fallbackArtifactInfo.artifactVersion,
                null,
                getVersionNumber(fallbackArtifactInfo.artifactVersion)
        );
    }

    protected Properties loadVersionProperties(Class<?> connectorClass) {
        Path artifactLocation = resolveCodeSourceLocation(connectorClass);
        if (artifactLocation == null) {
            LOG.warn("No artifact location found while loading explicit version metadata for connector [{}]", connectorClass.getName());
            return new Properties();
        }

        if (Files.isDirectory(artifactLocation)) {
            return loadVersionPropertiesFromDirectory(connectorClass, artifactLocation);
        }

        return loadVersionPropertiesFromJar(connectorClass, artifactLocation);
    }

    protected Properties loadVersionPropertiesFromDirectory(Class<?> connectorClass, Path artifactLocation) {
        Path resourcePath = artifactLocation.resolve(VERSION_PROPERTIES_PATH);
        if (!Files.exists(resourcePath)) {
            LOG.debug("Explicit version properties [{}] not found in exploded artifact for connector [{}]", resourcePath, connectorClass.getName());
            return new Properties();
        }

        try (InputStream inputStream = Files.newInputStream(resourcePath)) {
            Properties versionProperties = new Properties();
            versionProperties.load(inputStream);
            LOG.debug("Loaded explicit version properties [{}] for connector [{}]", resourcePath, connectorClass.getName());
            return versionProperties;
        } catch (IOException ex) {
            LOG.warn("Error loading explicit version properties [{}] for connector [{}]", resourcePath, connectorClass.getName(), ex);
            return new Properties();
        }
    }

    protected Properties loadVersionPropertiesFromJar(Class<?> connectorClass, Path artifactLocation) {
        try (JarFile jarFile = new JarFile(artifactLocation.toFile())) {
            JarEntry jarEntry = jarFile.getJarEntry(VERSION_PROPERTIES_PATH);
            if (jarEntry == null) {
                LOG.debug("Explicit version properties [{}] not found in connector artifact [{}] for connector [{}]",
                        VERSION_PROPERTIES_PATH, artifactLocation, connectorClass.getName());
                return new Properties();
            }

            try (InputStream inputStream = jarFile.getInputStream(jarEntry)) {
                Properties versionProperties = new Properties();
                versionProperties.load(inputStream);
                LOG.debug("Loaded explicit version properties [{}] from artifact [{}] for connector [{}]",
                        VERSION_PROPERTIES_PATH, artifactLocation, connectorClass.getName());
                return versionProperties;
            }
        } catch (IOException ex) {
            LOG.warn("Error loading explicit version properties from artifact [{}] for connector [{}]", artifactLocation, connectorClass.getName(), ex);
            return new Properties();
        }
    }

    protected Path resolveCodeSourceLocation(Class<?> connectorClass) {
        URL codeSource = connectorClass.getProtectionDomain().getCodeSource().getLocation();
        if (codeSource == null) {
            LOG.warn("No code source found for connector [{}]", connectorClass.getName());
            return null;
        }

        try {
            Path artifactLocation = Path.of(codeSource.toURI());
            LOG.debug("Resolved artifact location [{}] for connector [{}]", artifactLocation, connectorClass.getName());
            return artifactLocation;
        } catch (URISyntaxException ex) {
            LOG.warn("Error resolving artifact location for connector [{}]", connectorClass.getName(), ex);
            return null;
        }
    }

    protected VersionInfo buildVersionInfoFromProperties(Properties versionProperties, String pluginName) {
        String artifactName = versionProperties.getProperty("Artifact-Name");
        String artifactVersion = versionProperties.getProperty("Artifact-Version");
        String builtTime = getBuiltTime(versionProperties);

        return new VersionInfo(
                StringUtils.defaultIfBlank(artifactName, pluginName),
                artifactVersion,
                builtTime,
                getVersionNumber(artifactVersion)
        );
    }

    protected boolean hasExplicitVersionInfo(Properties versionProperties) {
        return StringUtils.isNotBlank(versionProperties.getProperty("Artifact-Name"))
            || StringUtils.isNotBlank(versionProperties.getProperty("Artifact-Version"))
            || StringUtils.isNotBlank(versionProperties.getProperty("Build-Time"));
    }

    protected String getVersionNumber(Properties versionProps) {
        String artifactVersion = versionProps.getProperty("Artifact-Version");
        return getVersionNumber(artifactVersion);
    }

    protected String getVersionNumber(String artifactVersion) {
        if (artifactVersion == null) {
            return null;
        }
        return artifactVersion.split("-")[0];
    }

    protected String getBuiltTime(Properties versionProps) {
        String buildTime = versionProps.getProperty("Build-Time");
        if (buildTime == null) {
            return null;
        }
        return buildTime + "|" + TimeZone.getTimeZone("UTC").getDisplayName();
    }

    protected FallbackArtifactInfo extractFallbackArtifactInfo(Path artifactLocation, String pluginName) {
        String fileName = artifactLocation.getFileName() != null ? artifactLocation.getFileName().toString() : null;
        if (StringUtils.isBlank(fileName)) {
            LOG.debug("Artifact file name is blank; using plugin name fallback [{}]", pluginName);
            return new FallbackArtifactInfo(pluginName, null);
        }

        String sanitizedFileName = StringUtils.removeEnd(fileName, ".jar");
        Matcher matcher = ARTIFACT_WITH_VERSION_PATTERN.matcher(sanitizedFileName);
        if (!matcher.matches()) {
            LOG.debug("Artifact file name [{}] does not match name-version pattern; using artifact name only fallback", sanitizedFileName);
            return new FallbackArtifactInfo(sanitizedFileName, null);
        }

        LOG.debug("Extracted fallback artifact info from file name [{}]: artifactName=[{}], artifactVersion=[{}]",
                sanitizedFileName, matcher.group(1), matcher.group(2));
        return new FallbackArtifactInfo(matcher.group(1), matcher.group(2));
    }

    protected VersionInfo buildPluginNameOnlyVersionInfo(String pluginName) {
        LOG.debug("Using plugin name only fallback [{}]", pluginName);
        return new VersionInfo(pluginName, null, null, null);
    }

    protected static class FallbackArtifactInfo {
        protected final String artifactName;
        protected final String artifactVersion;

        protected FallbackArtifactInfo(String artifactName, String artifactVersion) {
            this.artifactName = artifactName;
            this.artifactVersion = artifactVersion;
        }
    }
}