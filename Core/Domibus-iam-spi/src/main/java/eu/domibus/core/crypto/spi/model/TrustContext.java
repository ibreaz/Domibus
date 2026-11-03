package eu.domibus.core.crypto.spi.model;

import eu.domibus.ext.domain.PartyIdDTO;

/**
 * Encapsulates trust verification data and user message context for domain crypto SPI.
 * <p>
 * The user message context holds the UserMessage the received message belongs to: the received UserMessage itself, or,
 * for a received receipt or error, the UserMessage this access point sent and the signal answers. The signer PartyId
 * names the party of that UserMessage expected to have signed the received message.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class TrustContext {

    protected TrustVerificationData trustVerificationData;
    protected UserMessageContext userMessageContext;
    protected PartyIdDTO signerPartyId;

    public TrustContext() {
    }

    public TrustContext(TrustVerificationData trustVerificationData, UserMessageContext userMessageContext, PartyIdDTO signerPartyId) {
        this.trustVerificationData = trustVerificationData;
        this.userMessageContext = userMessageContext;
        this.signerPartyId = signerPartyId;
    }

    public TrustVerificationData getTrustVerificationData() {
        return trustVerificationData;
    }

    public void setTrustVerificationData(TrustVerificationData trustVerificationData) {
        this.trustVerificationData = trustVerificationData;
    }

    public UserMessageContext getUserMessageContext() {
        return userMessageContext;
    }

    public void setUserMessageContext(UserMessageContext userMessageContext) {
        this.userMessageContext = userMessageContext;
    }

    /**
     * The PartyId of the party expected to have signed the received message: the (first) From PartyId of a received
     * UserMessage, the (first) To PartyId of the UserMessage a received receipt or error answers.
     */
    public PartyIdDTO getSignerPartyId() {
        return signerPartyId;
    }

    public void setSignerPartyId(PartyIdDTO signerPartyId) {
        this.signerPartyId = signerPartyId;
    }
}
