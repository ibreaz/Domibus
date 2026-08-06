package eu.domibus.core.crypto.spi;

import eu.domibus.ext.domain.DomibusVersionProvider;

/**
 * Interface implemented by IAM SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-iam-spi against which the implementation was built.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusIamSpiVersionProvider extends DomibusVersionProvider {

    /**
     * Returns the declared domibus-iam-spi Maven version.
     *
     * @return Maven version string of domibus-iam-spi used at build time
     */
    default String getDomibusIamSpiVersion() {
        return readVersionProperty("domibus/versions/domibus-iam-spi-version.properties", "domibus.iam.spi.version");
    }
}
