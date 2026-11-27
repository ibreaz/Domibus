package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.common.model.configuration.Party;


/**
 * DTO class responsible for holding the data following the check if the dynamic discovery in SMP should be triggered
 *
 * @author Cosmin Baciu
 * @since 5.1.1
 */
public class DynamicDiscoveryCheckResult {

    /**
     * True if dynamic discovery in SMP should be triggered
     */
    protected boolean performDynamicDiscovery;

    /**
     * True if the cached SMP lookup must be discarded before dynamic discovery is performed, so that
     * the lookup is repeated in SMP instead of reusing certificates cached before a renewal
     */
    protected boolean refreshCachedLookup;

    /**
     * The key in the SMP lookup cache for the final recipient
     */
    protected String dynamicDiscoveryLookupCacheKey;

    /**
     * The source of the value used for performing the dynamic discovery eg finalRecipient or partyTo
     */
    protected DynamicDiscoveryValueSource dynamicDiscoveryValueSource;

    /**
     * The SMP dynamic discovery result if it is present in the cache
     */
    protected EndpointInfo endpointInfo;

    /**
     * The receiver party details extracted from the SMP lookup
     */
    protected PartyEndpointInfo partyEndpointInfo;

    /**
     * The receiver party if it is already present in the PMode->responderParties
     */
    protected Party pmodeReceiverParty;

    public boolean isPerformDynamicDiscovery() {
        return performDynamicDiscovery;
    }

    public void setPerformDynamicDiscovery(boolean performDynamicDiscovery) {
        this.performDynamicDiscovery = performDynamicDiscovery;
    }

    public boolean isRefreshCachedLookup() {
        return refreshCachedLookup;
    }

    public void setRefreshCachedLookup(boolean refreshCachedLookup) {
        this.refreshCachedLookup = refreshCachedLookup;
    }

    public EndpointInfo getEndpointInfo() {
        return endpointInfo;
    }

    public void setEndpointInfo(EndpointInfo endpointInfo) {
        this.endpointInfo = endpointInfo;
    }

    public PartyEndpointInfo getPartyEndpointInfo() {
        return partyEndpointInfo;
    }

    public void setPartyEndpointInfo(PartyEndpointInfo partyEndpointInfo) {
        this.partyEndpointInfo = partyEndpointInfo;
    }

    public Party getPmodeReceiverParty() {
        return pmodeReceiverParty;
    }

    public void setPmodeReceiverParty(Party pmodeReceiverParty) {
        this.pmodeReceiverParty = pmodeReceiverParty;
    }

    public String getDynamicDiscoveryLookupCacheKey() {
        return dynamicDiscoveryLookupCacheKey;
    }

    public void setDynamicDiscoveryLookupCacheKey(String finalRecipientCacheKey) {
        this.dynamicDiscoveryLookupCacheKey = finalRecipientCacheKey;
    }

    public DynamicDiscoveryValueSource getDynamicDiscoveryValueSource() {
        return dynamicDiscoveryValueSource;
    }

    public void setDynamicDiscoveryValueSource(DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        this.dynamicDiscoveryValueSource = dynamicDiscoveryValueSource;
    }
}
