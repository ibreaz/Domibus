package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.springframework.stereotype.Service;
import java.util.PrimitiveIterator;

/** Generates internal names; the original PartyId/type remain the protocol identity. */
@Service
public class DynamicPartyNameGenerator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicPartyNameGenerator.class);
    private static final int READABLE_PART_LENGTH = 24;
    private static final int HASH_LENGTH = 16;

    public String generatePartyName(String partyIdentifier, String partyType) {
        Validate.notEmpty(partyIdentifier, "A dynamic party identifier is required");
        final String canonicalIdentifier = canonicalizeIdentityPart(partyIdentifier);
        // PMode identity resolution treats absent and empty types as equivalent.
        final String canonicalType = canonicalizeIdentityPart(StringUtils.defaultString(partyType));
        final String identity = canonicalIdentifier.length() + ":" + canonicalIdentifier
                + canonicalType.length() + ":" + canonicalType;
        final String readableIdentifier = StringUtils.left(canonicalIdentifier.replaceAll("[^a-z0-9._-]+", "_"), READABLE_PART_LENGTH);
        final String partyName = "dyn_disc_" + readableIdentifier + "_" + DigestUtils.sha256Hex(identity).substring(0, HASH_LENGTH);
        LOG.debug("Generated internal name [{}] for dynamic PartyId [{}] and type [{}]", partyName, partyIdentifier, partyType);
        return partyName;
    }

    private String canonicalizeIdentityPart(String value) {
        // Match Java's equalsIgnoreCase semantics, including Unicode case variants; do not trim.
        final StringBuilder canonical = new StringBuilder();
        final PrimitiveIterator.OfInt codePoints = value.codePoints().iterator();
        while (codePoints.hasNext()) {
            canonical.appendCodePoint(Character.toLowerCase(Character.toUpperCase(codePoints.nextInt())));
        }
        return canonical.toString();
    }
}
