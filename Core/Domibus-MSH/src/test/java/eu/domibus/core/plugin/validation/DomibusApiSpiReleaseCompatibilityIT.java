package eu.domibus.core.plugin.validation;

import eu.domibus.api.plugin.DomibusApiSpiVersionException;
import eu.domibus.plugin.PluginApiVersionReader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Properties;

import static eu.domibus.core.plugin.validation.DomibusApiSpiVersionValidator.*;

/**
 * Integration test that verifies release compatibility review markers in domibus-supported-api-ranges.properties.
 *
 * <p>This test is active and enforces strict version matching only for official release builds (versions NOT containing "-SNAPSHOT").
 * For release builds, all review markers (e.g. domibus-msh-spi.compatibility.reviewed.for) must be updated to match the current release version.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public class DomibusApiSpiReleaseCompatibilityIT {

    private String domibusVersion;
    private Properties supportedRangesProps;

    @BeforeEach
    public void setUp() throws Exception {
        supportedRangesProps = loadProperties(RANGES_RESOURCE);
        Properties versionProps = loadProperties("config/version.properties");
        domibusVersion = versionProps.getProperty("Artifact-Version");
    }

    @Test
    public void testReleaseCompatibilityReviewMarkersMatchProjectVersion() {
        Assertions.assertNotNull(domibusVersion, "Artifact-Version in config/version.properties must not be null");

        // Activate and fail build ONLY for released versions of Domibus (versions not containing -SNAPSHOT)
        if (domibusVersion.contains("-SNAPSHOT")) {
            System.out.println("Skipping release compatibility review marker verification for SNAPSHOT build: [" + domibusVersion + "]");
            Assumptions.assumeFalse(domibusVersion.contains("-SNAPSHOT"), "Release compatibility test is executed only for release builds.");
            return;
        }

        verifyReviewMarker(PLUGIN_API_KEY_MIN.replace(".supported.min", ".compatibility.reviewed.for"));
        verifyReviewMarker(IAM_SPI_KEY_MIN.replace(".supported.min", ".compatibility.reviewed.for"));
        verifyReviewMarker(CONFIG_SPI_KEY_MIN.replace(".supported.min", ".compatibility.reviewed.for"));
        verifyReviewMarker(MSH_SPI_KEY_MIN.replace(".supported.min", ".compatibility.reviewed.for"));
    }

    private void verifyReviewMarker(String markerKey) {
        String reviewedForVersion = supportedRangesProps.getProperty(markerKey);
        Assertions.assertNotNull(reviewedForVersion, "Review marker property [" + markerKey + "] must be present in " + RANGES_RESOURCE);
        Assertions.assertEquals(domibusVersion, reviewedForVersion,
                "Release compatibility review marker [" + markerKey + "] in " + RANGES_RESOURCE + " must be reviewed and updated to match the current release version [" + domibusVersion + "].");
    }

    private Properties loadProperties(String resourceName) throws Exception {
        InputStream is = new PluginApiVersionReader(resourceName, null).getResourceAsStream(resourceName);
        if (is == null) {
            throw new DomibusApiSpiVersionException("Resource [" + resourceName + "] not found on classpath.");
        }
        Properties props = new Properties();
        try (InputStream stream = is) {
            props.load(stream);
        }
        return props;
    }
}
