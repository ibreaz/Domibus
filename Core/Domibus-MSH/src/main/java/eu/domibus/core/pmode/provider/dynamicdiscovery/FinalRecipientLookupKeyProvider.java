package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.ServiceEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.message.UserMessageServiceHelper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Describes the complete FINAL_RECIPIENT lookup context of a message and derives its key. The same description
 * is used for SMP metadata caching, lookup persistence and PUSH routing, so that a final recipient keeps a
 * separate URL for each document type and process instead of one URL for all of them.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service
public class FinalRecipientLookupKeyProvider {

    private static final String PART_SEPARATOR = " | ";

    private static final String MISSING_VALUE = "-";

    private final DomainContextProvider domainProvider;

    private final UserMessageServiceHelper userMessageServiceHelper;

    private final SecurityProviderService securityProviderService;

    /** Uses the active domain, the message's final recipient property and the configured digest provider. */
    public FinalRecipientLookupKeyProvider(DomainContextProvider domainProvider,
                                           UserMessageServiceHelper userMessageServiceHelper,
                                           SecurityProviderService securityProviderService) {
        this.domainProvider = domainProvider;
        this.userMessageServiceHelper = userMessageServiceHelper;
        this.securityProviderService = securityProviderService;
    }

    /**
     * Builds the readable lookup context of a message: discovery source, domain, final recipient value and
     * type, action, service value and service type, in that order and separated by {@code " | "}. For example
     * {@code FINAL_RECIPIENT | default | 0208:1234 | iso6523-actorid-upis | TC1Leg1 | bdx:noprocess | tc1}.
     * A missing value is written as {@code -}, so an absent and an empty type describe the same context and
     * the text never has an empty part or a trailing space. A backslash or vertical bar inside a value, and a
     * value that is itself a single dash, are escaped with a backslash, so two different contexts never
     * produce the same text. Values are not normalized otherwise.
     */
    public String getLookupContext(UserMessage userMessage) {
        final ServiceEntity service = userMessage.getService();
        final String serviceValue = service == null ? null : service.getValue();
        final String serviceType = service == null ? null : service.getType();
        final List<String> contextParts = Arrays.asList(
                DynamicDiscoveryValueSource.FINAL_RECIPIENT.name(),
                domainProvider.getCurrentDomain().getCode(),
                userMessageServiceHelper.getFinalRecipientValue(userMessage),
                userMessageServiceHelper.getFinalRecipientType(userMessage),
                userMessage.getActionValue(),
                serviceValue,
                serviceType);
        final List<String> escapedParts = new ArrayList<>();
        for (String contextPart : contextParts) {
            escapedParts.add(escapeContextPart(contextPart));
        }
        return String.join(PART_SEPARATOR, escapedParts);
    }

    /**
     * Derives the fixed-length key stored with a lookup from its readable context: the SHA-256 digest as
     * 64 lowercase hex characters. The readable context can exceed what a unique database key allows.
     */
    public String getLookupKey(String lookupContext) {
        return securityProviderService.sha256Hex(lookupContext);
    }

    /**
     * Writes a missing or empty value as a dash and escapes what could be mistaken for a separator or for
     * that dash: a backslash, a vertical bar, and a value consisting of a single dash.
     */
    private String escapeContextPart(String contextPart) {
        if (contextPart == null || contextPart.isEmpty()) {
            return MISSING_VALUE;
        }
        final String escapedPart = contextPart.replace("\\", "\\\\").replace("|", "\\|");
        if (MISSING_VALUE.equals(escapedPart)) {
            return "\\" + MISSING_VALUE;
        }
        return escapedPart;
    }

}
