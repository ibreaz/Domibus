package eu.domibus.plugin.ws.connector;

import eu.domibus.api.diagnostics.VersionInfo;
import eu.domibus.plugin.ws.AbstractWSPluginTestIT;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.TimeZone;

class WSPluginVersionInfoIT extends AbstractWSPluginTestIT {

    @Test
    void getVersionInfoReturnsPluginArtifactMetadata() throws IOException {
        Properties versionProperties = loadVersionProperties();

        VersionInfo versionInfo = wsPluginConnector.getVersionInfo();

        Assertions.assertNotNull(versionInfo);
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Name"), versionInfo.getArtifactName());
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Version"), versionInfo.getArtifactVersion());
        Assertions.assertEquals(versionProperties.getProperty("Artifact-Version").split("-")[0], versionInfo.getVersionNumber());
        Assertions.assertEquals(versionProperties.getProperty("Build-Time") + "|" + TimeZone.getTimeZone("UTC").getDisplayName(), versionInfo.getBuiltTime());
    }

    private Properties loadVersionProperties() throws IOException {
        Properties properties = new Properties();
        try (InputStream inputStream = WSPluginImpl.class.getClassLoader().getResourceAsStream("config/version.properties")) {
            Assertions.assertNotNull(inputStream);
            properties.load(inputStream);
        }
        return properties;
    }
}