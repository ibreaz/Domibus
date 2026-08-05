package eu.domibus.plugin;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;

import java.io.InputStream;
import java.util.Properties;

/**
 * Shared helper for reading component-owned version properties from classpath resources.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public class PluginApiVersionReader {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PluginApiVersionReader.class);

    private final String resourceName;
    private final String propertyName;

    public PluginApiVersionReader(String resourceName, String propertyName) {
        this.resourceName = resourceName;
        this.propertyName = propertyName;
    }

    public String readVersion() {
        if (StringUtils.isBlank(resourceName) || StringUtils.isBlank(propertyName)) {
            LOG.warn("Resource name or property name is blank. Cannot read version.");
            return null;
        }

        // First try Thread Context ClassLoader, fallback to this class's ClassLoader
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = PluginApiVersionReader.class.getClassLoader();
        }

        try (InputStream is = classLoader.getResourceAsStream(resourceName)) {
            if (is == null) {
                // Try fallback to ClassLoader of PluginApiVersionReader
                try (InputStream isFallback = PluginApiVersionReader.class.getClassLoader().getResourceAsStream(resourceName)) {
                    if (isFallback == null) {
                        LOG.warn("Resource [{}] not found on classpath.", resourceName);
                        return null;
                    }
                    return loadProperty(isFallback);
                }
            }
            return loadProperty(is);
        } catch (Exception e) {
            LOG.error("Failed to read property [{}] from resource [{}]", propertyName, resourceName, e);
            return null;
        }
    }

    private String loadProperty(InputStream is) throws Exception {
        Properties properties = new Properties();
        properties.load(is);
        String version = properties.getProperty(propertyName);
        if (StringUtils.isBlank(version)) {
            LOG.warn("Property [{}] in resource [{}] is blank or missing.", propertyName, resourceName);
            return null;
        }
        return version.trim();
    }
}
