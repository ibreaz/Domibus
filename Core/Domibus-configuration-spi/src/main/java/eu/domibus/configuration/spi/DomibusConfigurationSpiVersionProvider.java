package eu.domibus.configuration.spi;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.util.Properties;

import static java.lang.System.Logger.Level.DEBUG;

/**
 * Interface implemented by Configuration SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-configuration-spi against which the implementation was built.
 *
 * <p>Extensions should use component-specific version-resource paths to avoid classpath collisions.
 * The default getter still uses the standard Configuration SPI path, which also exists in Core.
 * Implementations using this default must read their own metadata even when the path is shared.
 * Parent-first classloader lookup can read Core's version instead of the external extension's, masking incompatible
 * or missing extension metadata. Reading only from the implementation's own archive or directory
 * prevents this substitution; missing metadata must not be borrowed from a superclass archive or another JAR.
 *
 * <p>Version-resource loading is also implemented in
 * {@code eu.domibus.ext.domain.DomibusVersionProvider}.
 * These contract modules have no shared runtime library for this code. Keep archive ownership,
 * proxy traversal and missing-metadata behavior aligned in both implementations.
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
     * Reads metadata only from the implementing component's archive or directory, traversing generated
     * subclasses without a class resource. Missing metadata does not fall back to superclass archives
     * or shared classloaders. Extensions not implementing this contract are outside this lookup.
     *
     * @param resourcePath the path to the version properties file on classpath
     * @param propertyName the name of the property key containing the version
     * @return the trimmed version, or null if the resource or property is missing, blank or unreadable
     */
    default String readVersionProperty(String resourcePath, String propertyName) {
        if (resourcePath == null || resourcePath.isBlank() || propertyName == null || propertyName.isBlank()) {
            LOGGER.log(DEBUG, "Cannot read version metadata: resource path or property name is blank.");
            return null;
        }
        try {
            URL resource = resolveVersionResource(removeLeadingSlashes(resourcePath));
            if (resource == null) {
                LOGGER.log(DEBUG, "No implementation archive found for version resource [{0}].", resourcePath);
                return null;
            }
            URLConnection connection = resource.openConnection();
            // Closing the stream must not leave a cached JAR handle across extension redeployments.
            connection.setUseCaches(false);
            try (InputStream stream = connection.getInputStream()) {
                return loadVersionProperty(stream, propertyName);
            }
        } catch (IOException | URISyntaxException e) {
            LOGGER.log(DEBUG, "Cannot read version property [" + propertyName + "] from [" + resourcePath + "].", e);
            return null;
        } catch (RuntimeException e) {
            LOGGER.log(DEBUG, "Invalid or inaccessible version metadata resource [" + resourcePath + "].", e);
            return null;
        }
    }

    /**
     * Removes leading slashes so the resource path is relative to the implementation archive root.
     */
    private String removeLeadingSlashes(String resourcePath) {
        return resourcePath.replaceFirst("^/+", "");
    }

    /**
     * Resolves the resource against the first class with a physical location in the provider hierarchy.
     * Generated subclass proxies may be skipped; missing metadata never changes the selected archive.
     *
     * <p>Calling {@code getClass().getClassLoader().getResourceAsStream(resourcePath)} does not restrict
     * lookup to the implementation's JAR. Parent-first delegation can return Core's resource at the same
     * path, hiding incompatible or missing extension metadata. Resolving the resource directly against
     * the implementation's archive or directory prevents this substitution.
     */
    private URL resolveVersionResource(String resourcePath) throws URISyntaxException, IOException {
        for (Class<?> component = getClass(); component != null && DomibusConfigurationSpiVersionProvider.class.isAssignableFrom(component);
             component = component.getSuperclass()) {
            String classEntry = component.getName().replace('.', '/') + ".class";
            URL classResource = component.getResource("/" + classEntry);
            if (classResource == null) {
                LOGGER.log(DEBUG, "Class [{0}] has no class resource; checking its provider superclass.", component.getName());
                continue;
            }
            String location = classResource.toExternalForm();
            if (!location.endsWith(classEntry)) {
                LOGGER.log(DEBUG, "Cannot determine the implementation archive from [{0}].", location);
                return null;
            }
            // Select the owner before opening metadata: a concrete superclass can belong to Core or another extension.
            String root = location.substring(0, location.length() - classEntry.length());
            URL resource = new URI((root + resourcePath).replace(" ", "%20")).toURL();
            LOGGER.log(DEBUG, "Reading component version metadata from [{0}].", resource);
            return resource;
        }
        LOGGER.log(DEBUG, "No class resource found in the version-provider hierarchy.");
        return null;
    }

    /**
     * Reads and trims the declared version; a missing or blank property is not a valid declaration.
     */
    private String loadVersionProperty(InputStream stream, String propertyName) throws IOException {
        Properties properties = new Properties();
        properties.load(stream);
        String value = properties.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            LOGGER.log(DEBUG, "Version property [{0}] is missing or blank.", propertyName);
            return null;
        }
        return value.trim();
    }
}
