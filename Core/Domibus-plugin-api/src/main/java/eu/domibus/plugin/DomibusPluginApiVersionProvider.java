package eu.domibus.plugin;

import eu.domibus.ext.domain.DomibusVersionProvider;

/**
 * Interface implemented by backend plugins to declare the Maven dependency version
 * of eu.domibus:domibus-plugin-api against which the plugin was built.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public interface DomibusPluginApiVersionProvider extends DomibusVersionProvider {

    /**
     * Returns the declared domibus-plugin-api Maven version.
     *
     * @return Maven version string of domibus-plugin-api used at build time
     */
    String getDomibusPluginApiVersion();
}
