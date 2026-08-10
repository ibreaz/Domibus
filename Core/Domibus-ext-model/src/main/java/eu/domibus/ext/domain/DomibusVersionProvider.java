package eu.domibus.ext.domain;

/**
 * Base interface for Domibus version provider contracts.
 * Provides a default method for reading Maven dependency version properties from classpath resources.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusVersionProvider {

    /**
     * Reads a version property from a specified classpath resource file.
     *
     * @param resourcePath the path to the version properties file on classpath
     * @param propertyName the name of the property key containing the version
     * @return the declared version string, or null if resource or property is not found
     */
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
