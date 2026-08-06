package eu.domibus.plugin;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Properties;

/**
 * Shared helper for reading component-owned version properties from classpath resources.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Component
public class PluginApiVersionReader {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PluginApiVersionReader.class);

    private final String resourceClasspath;
    private final String propertyName;

    /**
     * Default constructor for Spring component scanning and dependency injection.
     */
    public PluginApiVersionReader() {
        this(null, null);
    }

    /**
     * Constructs a new version reader for a resource on the classpath.
     *
     * @param resourceClasspath the classpath location of the properties file (e.g. "domibus-fs-plugin-api-version.properties" or "config/my-version.properties")
     * @param propertyName the property key to read
     */
    public PluginApiVersionReader(String resourceClasspath, String propertyName) {
        this.resourceClasspath = resourceClasspath;
        this.propertyName = propertyName;
    }

    public String readVersion(String resourceClasspath, String propertyName) {
        if (StringUtils.isBlank(resourceClasspath) || StringUtils.isBlank(propertyName)) {
            LOG.warn("Resource classpath or property name is blank. Cannot read version.");
            return null;
        }

        InputStream is = getResourceAsStream(resourceClasspath);
        if (is == null) {
            LOG.warn("Resource [{}] not found on classpath.", resourceClasspath);
            return null;
        }

        try (InputStream autoCloseableStream = is) {
            return loadProperty(autoCloseableStream, propertyName);
        } catch (Exception e) {
            LOG.error("Failed to read property [{}] from resource [{}]", propertyName, resourceClasspath, e);
            return null;
        }
    }

    public String readVersion() {
        return readVersion(this.resourceClasspath, this.propertyName);
    }

    /**
     * Retrieves an InputStream for a resource on the classpath using Thread Context ClassLoader
     * with fallback to this class's ClassLoader.
     *
     * @param resourceClasspath the classpath location of the resource
     * @return the {@link InputStream} for the resource, or {@code null} if not found
     */
    public InputStream getResourceAsStream(String resourceClasspath) {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        if (contextClassLoader != null) {
            InputStream is = contextClassLoader.getResourceAsStream(resourceClasspath);
            if (is != null) {
                return is;
            }
        }
        return PluginApiVersionReader.class.getClassLoader().getResourceAsStream(resourceClasspath);
    }

    private String loadProperty(InputStream is, String propertyName) throws Exception {
        Properties properties = new Properties();
        properties.load(is);
        String version = properties.getProperty(propertyName);
        if (StringUtils.isBlank(version)) {
            LOG.warn("Property [{}] is blank or missing in version properties file.", propertyName);
            return null;
        }
        return version.trim();
    }
}
