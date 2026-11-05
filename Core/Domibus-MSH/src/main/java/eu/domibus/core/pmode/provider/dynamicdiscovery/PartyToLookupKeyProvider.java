package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;

/**
 * Shared PARTY_TO key for SMP metadata caching, lookup persistence and PUSH routing.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class PartyToLookupKeyProvider {

    private final DomainContextProvider domainProvider;

    private final SecurityProviderService securityProviderService;

    /** Uses the active domain and configured digest provider when generating each lookup key. */
    public PartyToLookupKeyProvider(DomainContextProvider domainProvider, SecurityProviderService securityProviderService) {
        this.domainProvider = domainProvider;
        this.securityProviderService = securityProviderService;
    }

    /**
     * Shares one PARTY_TO key calculation between SMP metadata caching, lookup persistence and PUSH
     * routing so the same party can retain different URLs for different service/action contexts.
     * Hashes source, domain, To PartyId/type, action and service value/type in that order using
     * length-prefixed values and SHA-256 (64 lowercase hex characters). Values are not normalized;
     * transport profile is not included. Requires a populated PartyInfo.To.ToPartyId, a nonblank
     * To PartyId value and a Service. PartyId type and service type may be null. Discovery validates
     * the required To before calling this method so missing input produces a correlated ebMS error.
     */
    public String getLookupKey(UserMessage userMessage) {
        final StringBuilder context = new StringBuilder();
        appendLookupKeyPart(context, DynamicDiscoveryValueSource.PARTY_TO.name());
        appendLookupKeyPart(context, domainProvider.getCurrentDomain().getCode());
        appendLookupKeyPart(context, userMessage.getPartyInfo().getToParty());
        appendLookupKeyPart(context, userMessage.getPartyInfo().getTo().getToPartyId().getType());
        appendLookupKeyPart(context, userMessage.getActionValue());
        appendLookupKeyPart(context, userMessage.getService().getValue());
        appendLookupKeyPart(context, userMessage.getService().getType());
        MessageDigest messageDigest = securityProviderService.sha256();
        return new DigestUtils(messageDigest).digestAsHex(context.toString());
    }

    /** Encodes Java string length and value, or {@code -1:} for null, preventing ambiguous field concatenation. */
    private void appendLookupKeyPart(StringBuilder context, String value) {
        if (value == null) {
            context.append("-1:");
            return;
        }
        context.append(value.length()).append(':').append(value);
    }
}
