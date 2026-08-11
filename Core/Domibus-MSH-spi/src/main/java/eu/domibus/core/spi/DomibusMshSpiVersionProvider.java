package eu.domibus.core.spi;

import eu.domibus.ext.domain.DomibusVersionProvider;

/**
 * Interface implemented by MSH SPI implementations to declare the Maven dependency version
 * of eu.domibus:domibus-MSH-spi against which the implementation was built.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusMshSpiVersionProvider extends DomibusVersionProvider {

    /**
     * Returns the declared domibus-MSH-spi Maven version.
     *
     * @return Maven version string of domibus-MSH-spi used at build time
     */
    default String getDomibusMshSpiVersion() {
        return readVersionProperty("domibus/versions/domibus-msh-spi-version.properties", "domibus.msh.spi.version");
    }
}
