package eu.domibus.api.pmode;

import eu.domibus.api.model.DynamicDiscoveryValueSource;

import java.security.cert.X509Certificate;
import java.util.List;

/**
 * Listens to events triggered by the Pmode management eg refresh pmode, etc
 *
 * @author Cosmin Baciu
 * @since 5.1.1
 */
public interface PModeEventListener {

    default String getName() {
        return this.getClass().getName();
    }

    void onRefreshPMode();


    /**
     * Receives resolved discovery metadata so listeners can persist source-specific routing and
     * retention data. PARTY_TO must remain usable without a finalRecipient property; listeners
     * must not confuse the internal party name with the wire identifier or certificate CN.
     *
     * @param finalRecipientValue message finalRecipient, possibly null for PARTY_TO
     * @param discoveredEndpointUrl discovered endpoint URL for either lookup source
     * @param partyName resolved internal PMode receiver name, not PartyId or certificate CN
     * @param partyType resolved receiver identifier type
     * @param partyProcessNames names of candidate processes supplied by discovery
     * @param certificateCn common name extracted from the discovered signing certificate
     * @param certificate discovered signing certificate used for retention metadata
     * @param dynamicDiscoveryValueSource source used for this resolution
     * @param lookupKey hash of the complete lookup context, persisted as the key of the lookup for either source;
     *                  null for a FINAL_RECIPIENT lookup without a lookup context
     * @param lookupContext readable lookup context of a FINAL_RECIPIENT lookup, of which {@code lookupKey} is the
     *                      digest, persisted next to the key; null for PARTY_TO
     */
    default void afterDynamicDiscoveryLookup(String finalRecipientValue,
                                     String discoveredEndpointUrl,
                                     String partyName,
                                     String partyType,
                                     List<String> partyProcessNames,
                                     String certificateCn,
                                     final X509Certificate certificate,
                                     DynamicDiscoveryValueSource dynamicDiscoveryValueSource,
                                     String lookupKey,
                                     String lookupContext) {
        // do nothing if not implemented
    }

}
