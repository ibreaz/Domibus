package eu.domibus.core.crypto.spi;

/**
 * Interface implemented by IAM SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-iam-spi against which the implementation was built.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusIamSpiVersionProvider {

    /**
     * Returns the declared domibus-iam-spi Maven version.
     *
     * @return Maven version string of domibus-iam-spi used at build time
     */
    default String getDomibusIamSpiVersion() {
        return readVersionProperty("domibus/versions/domibus-iam-spi-version.properties", "domibus.iam.spi.version");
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
