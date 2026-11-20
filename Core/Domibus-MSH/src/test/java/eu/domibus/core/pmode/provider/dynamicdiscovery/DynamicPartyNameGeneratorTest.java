package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.core.util.SecurityProviderServiceImpl;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.crypto.SecurityProviderService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies deterministic dynamic party names, identity encoding and name length limits.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
class DynamicPartyNameGeneratorTest {

    private final DomibusPropertyProvider securityProviderProperties = org.mockito.Mockito.mock(DomibusPropertyProvider.class);

    private final SecurityProviderService securityProviderService = new SecurityProviderServiceImpl(securityProviderProperties);

    private final DynamicPartyNameGenerator generator = new DynamicPartyNameGenerator(securityProviderService);

    @Test
    void stableVectorAndCaseEquivalentIdentities() {
        final String identifier = "domibus-dyn-disc-party-with-party-name-not-matching-certificate-cn";
        final String type = "urn:fdc:peppol.eu:2017:identifiers:ap";
        final String expected = "dyn_disc_domibus-dyn-disc-party-w_a5acfd6a876487d9";
        assertEquals(expected, generator.generatePartyName(identifier, type));
        assertEquals(expected, new DynamicPartyNameGenerator(securityProviderService).generatePartyName(identifier.toUpperCase(java.util.Locale.ROOT), type));
        assertEquals(generator.generatePartyName("I", "SIGMA_Σ"), generator.generatePartyName("ı", "sigma_ς"));
        assertEquals(generator.generatePartyName("party", null), generator.generatePartyName("party", ""));
    }

    @Test
    void identityBoundariesAndFullIdentifierDetermineHash() {
        assertNotEquals(generator.generatePartyName("ab", "c"), generator.generatePartyName("a", "bc"));
        assertNotEquals(generator.generatePartyName("party", "type-a"), generator.generatePartyName("party", "type-b"));
        assertNotEquals(generator.generatePartyName("party", null), generator.generatePartyName("party", " "));
        assertNotEquals(generator.generatePartyName("x".repeat(24) + "a", "t"), generator.generatePartyName("x".repeat(24) + "b", "t"));
        assertNotEquals(generator.generatePartyName("party/a", "t"), generator.generatePartyName("party:a", "t"));
    }

    @Test
    void safeBoundedNamesAndRequiredIdentifier() {
        final String name = generator.generatePartyName("urn:example/" + "å".repeat(200), "urn:type");
        assertTrue(name.matches("dyn_disc_[a-z0-9._-]{1,24}_[0-9a-f]{16}"));
        assertTrue(name.length() <= 50);
        assertThrows(IllegalArgumentException.class, () -> generator.generatePartyName("", "type"));
        assertThrows(NullPointerException.class, () -> generator.generatePartyName(null, "type"));
    }
}
