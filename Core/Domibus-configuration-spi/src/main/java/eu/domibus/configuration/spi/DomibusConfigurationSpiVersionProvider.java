package eu.domibus.configuration.spi;

/**
 * Interface implemented by Configuration SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-configuration-spi against which the implementation was built.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusConfigurationSpiVersionProvider {

    /**
     * Returns the declared domibus-configuration-spi Maven version.
     *
     * @return Maven version string of domibus-configuration-spi used at build time
     */
    default String getDomibusConfigurationSpiVersion() {
        return readVersionProperty("domibus/versions/domibus-configuration-spi-version.properties", "domibus.configuration.spi.version");
    }

    default String readVersionProperty(String resourcePath, String propertyName) {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        java.io.InputStream is = contextClassLoader != null ? contextClassLoader.getResourceAsStream(resourcePath) : null;
        if (is == null) {
            is = getClass().getClassLoader().getResourceAsStream(resourcePath);
        }
        if (is == null) {
            return null;
        }
        try (java.io.InputStream autoCloseableStream = is) {
            java.util.Properties properties = new java.util.Properties();
            properties.load(autoCloseableStream);
            return properties.getProperty(propertyName);
        } catch (Exception e) {
            return null;
        }
    }
}
