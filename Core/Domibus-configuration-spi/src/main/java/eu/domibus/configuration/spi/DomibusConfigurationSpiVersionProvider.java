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
    String getDomibusConfigurationSpiVersion();
}
