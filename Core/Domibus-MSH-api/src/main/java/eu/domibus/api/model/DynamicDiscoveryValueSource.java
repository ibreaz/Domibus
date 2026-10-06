package eu.domibus.api.model;

/**
 * Enum representing the types of values for performing the dynamic discovery.
 * <p>
 * FINAL_RECIPIENT: Domibus uses the final recipient value from the UserMessage properties
 * PARTY_TO: Domibus uses the PartyTo value.
 * </p>
 *
 * @since 5.2
 * @author Cosmin Baciu
 */
public enum DynamicDiscoveryValueSource {

    FINAL_RECIPIENT(true, false),
    PARTY_TO(false, true);

    private final boolean finalRecipientLookup;
    private final boolean partyToLookup;

    /** Defines source classification once so lookup consumers need not duplicate enum comparisons. */
    DynamicDiscoveryValueSource(boolean finalRecipientLookup, boolean partyToLookup) {
        this.finalRecipientLookup = finalRecipientLookup;
        this.partyToLookup = partyToLookup;
    }

    /** Identifies final-recipient lookup for its recipient-based persistence and URL cache; does not trigger discovery. */
    public boolean isFinalRecipientLookup() {
        return finalRecipientLookup;
    }

    /** Identifies PARTY_TO lookup for context-key persistence/routing, independently of a finalRecipient property. */
    public boolean isPartyToLookup() {
        return partyToLookup;
    }
}
