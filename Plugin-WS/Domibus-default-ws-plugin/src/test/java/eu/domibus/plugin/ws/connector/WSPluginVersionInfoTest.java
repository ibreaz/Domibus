package eu.domibus.plugin.ws.connector;

import eu.domibus.api.diagnostics.VersionInfo;
import eu.domibus.plugin.BackendConnectorVersionService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.TimeZone;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

class WSPluginVersionInfoTest {

    private final BackendConnectorVersionService backendConnectorVersionService = new BackendConnectorVersionService();

    @Test
    void getVersionInfoReturnsExplicitVersionMetadataForDefaultWsPlugin() throws IOException {
        Properties versionProperties = loadVersionProperties();

        VersionInfo versionInfo = backendConnectorVersionService.getVersionInfo(WSPluginImpl.class, WSPluginImpl.PLUGIN_NAME);

        Assertions.assertNotNull(versionInfo);
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Name"), versionInfo.getArtifactName());
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Version"), versionInfo.getArtifactVersion());
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Version").split("-")[0], versionInfo.getVersionNumber());
        Assertions.assertEquals(versionProperties.getProperty("Build-Time") + "|" + TimeZone.getTimeZone("UTC").getDisplayName(), versionInfo.getBuiltTime());
    }

    @Test
    void getVersionInfoFallsBackToArtifactFileNameWhenVersionPropertiesAreMissing() throws Exception {
        Properties versionProperties = loadVersionProperties();
        String artifactName = versionProperties.getProperty("Artifact-Name");
        String artifactVersion = versionProperties.getProperty("Artifact-Version");
        Path temporaryJar = createJarWithoutVersionProperties(artifactName + "-" + artifactVersion + ".jar");

        try (ChildFirstClassLoader classLoader = new ChildFirstClassLoader(temporaryJar.toUri().toURL(), WSPluginImpl.class.getName(), WSPluginVersionInfoTest.class.getClassLoader())) {
            Class<?> pluginClass = classLoader.loadClass(WSPluginImpl.class.getName());

            VersionInfo versionInfo = backendConnectorVersionService.getVersionInfo(pluginClass, WSPluginImpl.PLUGIN_NAME);

            Assertions.assertNotNull(versionInfo);
            Assertions.assertEquals(artifactName, versionInfo.getArtifactName());
            Assertions.assertEquals(artifactVersion, versionInfo.getArtifactVersion());
            Assertions.assertEquals(artifactVersion.split("-")[0], versionInfo.getVersionNumber());
            Assertions.assertNull(versionInfo.getBuiltTime());
        }
    }

    private Properties loadVersionProperties() throws IOException {
        Properties properties = new Properties();
        try (InputStream inputStream = WSPluginImpl.class.getClassLoader().getResourceAsStream("config/version.properties")) {
            Assertions.assertNotNull(inputStream);
            properties.load(inputStream);
        }
        return properties;
    }

    private Path createJarWithoutVersionProperties(String jarFileName) throws IOException {
        Path temporaryJar = Files.createTempDirectory("ws-plugin-version-info").resolve(jarFileName);
        try (JarOutputStream jarOutputStream = new JarOutputStream(Files.newOutputStream(temporaryJar));
             InputStream classStream = getWsPluginClassStream()) {
            jarOutputStream.putNextEntry(new JarEntry("eu/domibus/plugin/ws/connector/WSPluginImpl.class"));
            classStream.transferTo(jarOutputStream);
            jarOutputStream.closeEntry();
        }
        return temporaryJar;
    }

    private InputStream getWsPluginClassStream() {
        InputStream classStream = WSPluginImpl.class.getResourceAsStream("WSPluginImpl.class");
        Assertions.assertNotNull(classStream);
        return classStream;
    }

    private static class ChildFirstClassLoader extends URLClassLoader {

        private final String targetClassName;

        private ChildFirstClassLoader(URL url, String targetClassName, ClassLoader parent) {
            super(new URL[]{url}, parent);
            this.targetClassName = targetClassName;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loadedClass = findLoadedClass(name);
                if (loadedClass == null && name.equals(targetClassName)) {
                    try {
                        loadedClass = findClass(name);
                    } catch (ClassNotFoundException ignored) {
                    }
                }
                if (loadedClass == null) {
                    loadedClass = super.loadClass(name, resolve);
                } else if (resolve) {
                    resolveClass(loadedClass);
                }
                return loadedClass;
            }
        }
    }
}