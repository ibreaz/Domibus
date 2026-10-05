package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.stereotype.Service;

/** Shared PARTY_TO key for SMP metadata caching, lookup persistence and PUSH routing. */
@Service
public class PartyToLookupKeyProvider {

    private final DomainContextProvider domainProvider;

    public PartyToLookupKeyProvider(DomainContextProvider domainProvider) {
        this.domainProvider = domainProvider;
    }

    public String getLookupKey(UserMessage userMessage) {
        final StringBuilder context = new StringBuilder();
        appendLookupKeyPart(context, DynamicDiscoveryValueSource.PARTY_TO.name());
        appendLookupKeyPart(context, domainProvider.getCurrentDomain().getCode());
        appendLookupKeyPart(context, userMessage.getPartyInfo().getToParty());
        appendLookupKeyPart(context, userMessage.getPartyInfo().getTo().getToPartyId().getType());
        appendLookupKeyPart(context, userMessage.getActionValue());
        appendLookupKeyPart(context, userMessage.getService().getValue());
        appendLookupKeyPart(context, userMessage.getService().getType());
        return DigestUtils.sha256Hex(context.toString());
    }

    // Preserve the persisted key encoding: distinguish field boundaries and null from empty.
    private void appendLookupKeyPart(StringBuilder context, String value) {
        if (value == null) {
            context.append("-1:");
            return;
        }
        context.append(value.length()).append(':').append(value);
    }
}
