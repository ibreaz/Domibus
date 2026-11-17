package eu.domibus.configuration.spi;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import static java.lang.System.Logger.Level.DEBUG;

/**
 * Interface implemented by Configuration SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-configuration-spi against which the implementation was built.
 *
 * <p>This helper requires exactly one resource at the requested complete classpath path, owned by
 * the implementing component's archive or directory. The same filename in different directories is
 * allowed; the same complete path in Core or another visible JAR is rejected. The requested version
 * property must exist and contain a non-blank value.
 *
 * <p>After validation, the reader opens the validated URL directly with caching disabled, without
 * another classloader lookup. External SPI implementations using this helper must override the
 * default getter to read a component-specific resource instead of Core's standard SPI path.
 *
 * <p>Generated subclasses without a class resource are traversed to their implementation class.
 * Version-resource validation is also implemented in {@code eu.domibus.ext.domain.DomibusVersionProvider}.
 * These modules have no shared runtime library. Keep uniqueness and ownership checks aligned.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusConfigurationSpiVersionProvider {

    /**
     * Uses JDK logging to avoid adding a DomibusLogger or Logback dependency to this contract module.
     * Diagnostics follow the runtime's JDK logging configuration.
     */
    static final System.Logger LOGGER = System.getLogger(DomibusConfigurationSpiVersionProvider.class.getName());

    /**
     * Returns the declared domibus-configuration-spi Maven version.
     *
     * @return Maven version string of domibus-configuration-spi used at build time
     */
    default String getDomibusConfigurationSpiVersion() {
        return readVersionProperty("domibus/versions/domibus-configuration-spi-version.properties", "domibus.configuration.spi.version");
    }

    /**
     * Returns the version declared in the component's validated resource.
     *
     * @param resourcePath the path to the version properties file on classpath
     * @param propertyName the name of the property key containing the version
     * @return the trimmed version, or null if owned metadata is missing, blank or unreadable
     * @throws IllegalStateException if the resource path occurs more than once on the component classpath
     */
    default String readVersionProperty(String resourcePath, String propertyName) {
        if (resourcePath == null || resourcePath.isBlank() || propertyName == null || propertyName.isBlank()) {
            LOGGER.log(DEBUG, "Cannot read version metadata: resource path or property name is blank.");
            return null;
        }
        try {
            URL resource = findUniqueVersionResource(removeLeadingSlashes(resourcePath));
            if (resource == null) {
                LOGGER.log(DEBUG, "No component-owned version resource found for [{0}].", resourcePath);
                return null;
            }
            return loadVersionProperty(resource, propertyName);
        } catch (IOException | IllegalArgumentException | SecurityException e) {
            LOGGER.log(DEBUG, "Cannot read version property [" + propertyName + "] from [" + resourcePath + "].", e);
            return null;
        }
    }

    /**
     * Removes leading slashes so the resource path is relative to the classpath root.
     */
    private String removeLeadingSlashes(String resourcePath) {
        return resourcePath.replaceFirst("^/+", "");
    }

    /**
     * Uses normal classloader lookup, rejecting duplicate paths and resources owned by another component.
     * A single matching resource is insufficient: it can belong to Core when an extension omits its file.
     */
    private URL findUniqueVersionResource(String resourcePath) throws IOException {
        List<URL> resources = Collections.list(getClass().getClassLoader().getResources(resourcePath));
        if (resources.size() > 1) {
            throw new IllegalStateException("Version resource [" + resourcePath + "] occurs more than once on the component classpath: " + resources);
        }
        if (resources.isEmpty() || !isResourceOwnedByComponent(resources.get(0))) {
            LOGGER.log(DEBUG, "Version resource [{0}] is absent from the component's own archive.", resourcePath);
            return null;
        }
        LOGGER.log(DEBUG, "Reading unique component version resource [{0}].", resources.get(0));
        return resources.get(0);
    }

    /**
     * Checks the resource location against the implementation's class resource. Generated proxies may
     * have no class resource; a concrete superclass must never supply missing extension metadata.
     */
    private boolean isResourceOwnedByComponent(URL resource) {
        for (Class<?> component = getClass(); component != null && DomibusConfigurationSpiVersionProvider.class.isAssignableFrom(component);
             component = component.getSuperclass()) {
            String classEntry = component.getName().replace('.', '/') + ".class";
            URL classResource = component.getResource("/" + classEntry);
            if (classResource == null) {
                LOGGER.log(DEBUG, "Class [{0}] has no class resource; checking its provider superclass.", component.getName());
                continue;
            }
            String location = classResource.toExternalForm();
            boolean owned = location.endsWith(classEntry)
                    && resource.toExternalForm().startsWith(location.substring(0, location.length() - classEntry.length()));
            LOGGER.log(DEBUG, "Version resource [{0}] belongs to component [{1}]: {2}.", resource, component.getName(), owned);
            return owned;
        }
        LOGGER.log(DEBUG, "No class resource found in the version-provider hierarchy.");
        return false;
    }

    /**
     * Reads and trims the version from the validated resource without another classloader lookup.
     * A missing or blank property is not a valid declaration.
     */
    private String loadVersionProperty(URL resource, String propertyName) throws IOException {
        URLConnection connection = resource.openConnection();
        // Closing the stream must not leave a cached JAR handle across extension redeployments.
        connection.setUseCaches(false);
        Properties properties = new Properties();
        try (InputStream stream = connection.getInputStream()) {
            properties.load(stream);
        }
        String value = properties.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            LOGGER.log(DEBUG, "Version property [{0}] is missing or blank.", propertyName);
            return null;
        }
        return value.trim();
    }
}
