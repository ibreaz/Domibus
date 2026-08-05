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
    String getDomibusIamSpiVersion();
}
