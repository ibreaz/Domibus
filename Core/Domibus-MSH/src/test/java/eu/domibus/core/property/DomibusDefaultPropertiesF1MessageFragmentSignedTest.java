package eu.domibus.core.property;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for the default signed parts in {@code domibus-default.properties}: besides {@code cid:Attachments},
 * {@code soap:Body} and {@code eb:Messaging}, they cover the Split-and-Join {@code MessageFragment} header
 * ({@code {http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/}MessageFragment}), which the 5.1 WS-SecurityPolicy
 * ({@code eDeliveryAS4Policy.xml}) signed, so that the metadata of a fragment cannot be changed without breaking the
 * signature.
 * <p>
 * The inbound parts default to the outbound ones, so a receiver requires the header as well. What signing and requiring
 * a header means for messages that do not carry it is tested with real WSS4J in
 * {@code MessageFragmentSignedF1EndToEndWss4jTest}.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class DomibusDefaultPropertiesF1MessageFragmentSignedTest {

    private static final String DEFAULT_PROPERTIES = "config/domibus-default.properties";

    private static final String OUT_SIGNATURE_PARTS = "domibus.security.profile.rsa.out.signature.parts";
    private static final String IN_SIGNATURE_PARTS = "domibus.security.profile.rsa.in.signature.parts";

    private Properties defaults;

    @BeforeEach
    void loadDefaults() throws Exception {
        defaults = new Properties();
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(DEFAULT_PROPERTIES)) {
            if (inputStream == null) {
                throw new IllegalStateException("Default properties not found on classpath: " + DEFAULT_PROPERTIES);
            }
            defaults.load(inputStream);
        }
    }

    @Test
    void defaultSignedPartsIncludeTheMessageFragmentHeader() {
        String signedParts = defaults.getProperty(OUT_SIGNATURE_PARTS);

        assertTrue(signedParts.contains("}Messaging;") && signedParts.contains("}Body;") && signedParts.contains("cid:Attachments"),
                "The default signed parts must still cover the ebMS header, the body and the attachments, got: " + signedParts);
        assertTrue(signedParts.contains("{Element}{http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/}MessageFragment;"),
                "The Split-and-Join MessageFragment header must be signed by default, got: " + signedParts);
    }

    @Test
    void inboundVerificationRequiresTheSameParts() {
        assertEquals("${" + OUT_SIGNATURE_PARTS + "}", defaults.getProperty(IN_SIGNATURE_PARTS),
                "The receiver requires the same default parts, so it requires a signed MessageFragment header as well");
    }
}
