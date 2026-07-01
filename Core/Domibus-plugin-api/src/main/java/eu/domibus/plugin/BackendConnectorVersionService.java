package eu.domibus.plugin;

import eu.domibus.api.diagnostics.VersionInfo;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.TimeZone;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Loads version metadata from the artifact containing the backend connector implementation.
 */
public class BackendConnectorVersionService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(BackendConnectorVersionService.class);

    static final String VERSION_PROPERTIES_PATH = "config/version.properties";

    public VersionInfo getVersionInfo(Class<?> connectorClass) {
        Properties versionProps = loadVersionProperties(connectorClass);
        return new VersionInfo(
                versionProps.getProperty("Artifact-Name"),
                versionProps.getProperty("Artifact-Version"),
                getBuiltTime(versionProps),
                getVersionNumber(versionProps)
        );
    }

    protected Properties loadVersionProperties(Class<?> connectorClass) {
        Properties versionProps = new Properties();
        URL codeSource = connectorClass.getProtectionDomain().getCodeSource().getLocation();

        try {
            if (codeSource == null) {
                LOG.warn("No code source found for connector [{}]", connectorClass.getName());
                return versionProps;
            }

            Path location = Path.of(codeSource.toURI());
            if (Files.isDirectory(location)) {
                Path resourcePath = location.resolve(VERSION_PROPERTIES_PATH);
                if (!Files.exists(resourcePath)) {
                    LOG.warn("The version properties [{}] were not found for connector [{}]", resourcePath, connectorClass.getName());
                    return versionProps;
                }
                try (InputStream inputStream = Files.newInputStream(resourcePath)) {
                    versionProps.load(inputStream);
                    return versionProps;
                }
            }

            try (JarFile jarFile = new JarFile(location.toFile())) {
                JarEntry jarEntry = jarFile.getJarEntry(VERSION_PROPERTIES_PATH);
                if (jarEntry == null) {
                    LOG.warn("The version properties [{}] were not found in connector artifact [{}]", VERSION_PROPERTIES_PATH, location);
                    return versionProps;
                }
                try (InputStream inputStream = jarFile.getInputStream(jarEntry)) {
                    versionProps.load(inputStream);
                    return versionProps;
                }
            }
        } catch (IOException | URISyntaxException ex) {
            LOG.warn("Error loading version properties for connector [{}]", connectorClass.getName(), ex);
        }

        return versionProps;
    }

    protected String getVersionNumber(Properties versionProps) {
        String artifactVersion = versionProps.getProperty("Artifact-Version");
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
}