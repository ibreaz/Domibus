package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.PrimitiveIterator;

/**
 * Generates internal names; the original PartyId/type remain the protocol identity.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicPartyNameGenerator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicPartyNameGenerator.class);

    private static final int READABLE_PART_LENGTH = 24;

    private static final int HASH_LENGTH = 16;

    private final SecurityProviderService securityProviderService;

    /** Uses the application digest provider without changing the dynamic-party naming format. */
    public DynamicPartyNameGenerator(SecurityProviderService securityProviderService) {
        this.securityProviderService = securityProviderService;
    }

    /**
     * Generates {@code dyn_disc_<readable-PartyId>_<identity-hash>} for new dynamic parties so
     * internal names remain separate from wire PartyId/type. The readable part is limited to
     * 24 characters; the hash is the first 16 hexadecimal SHA-256 characters of the canonical,
     * length-prefixed identifier/type pair. Null and empty types are treated alike.
     * For PartyId {@code red_gw} and type {@code urn:fdc:peppol.eu:2017:identifiers:ap},
     * the generated party name is {@code dyn_disc_red_gw_7ae82bf55c923a4c}.
     * <p>
     * Sender authorization also regenerates this name to recognize the naming scheme before
     * using the original PartyId in the certificate subject check. The generated name is not
     * expected in the remote certificate. Callers must check whether a party already uses the name; this method does
     * not reserve a name or prove that it is available.
     */
    public String generatePartyName(String partyIdentifier, String partyType) {
        Validate.notEmpty(partyIdentifier, "A dynamic party identifier is required");
        final String canonicalIdentifier = canonicalizeIdentityPart(partyIdentifier);
        // PMode identity resolution treats absent and empty types as equivalent.
        final String canonicalType = canonicalizeIdentityPart(StringUtils.defaultString(partyType));
        final String identity = canonicalIdentifier.length() + ":" + canonicalIdentifier
                + canonicalType.length() + ":" + canonicalType;
        final String readableIdentifier = StringUtils.left(canonicalIdentifier.replaceAll("[^a-z0-9._-]+", "_"), READABLE_PART_LENGTH);
        MessageDigest messageDigest = securityProviderService.sha256();
        String identityDigest = new DigestUtils(messageDigest).digestAsHex(identity);
        final String partyName = "dyn_disc_" + readableIdentifier + "_" + identityDigest.substring(0, HASH_LENGTH);
        LOG.debug("Generated internal name [{}] for dynamic PartyId [{}] and type [{}]", partyName, partyIdentifier, partyType);
        return partyName;
    }

    /**
     * Canonicalizes Unicode case variants with lower(upper(code point)) to follow the existing
     * case-insensitive identity comparison. Does not trim: whitespace remains part of the identity
     * and must not silently map distinct configured values to the same generated name.
     */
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
