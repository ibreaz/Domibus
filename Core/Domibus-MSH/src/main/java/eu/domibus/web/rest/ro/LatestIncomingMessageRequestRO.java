package eu.domibus.web.rest.ro;

import eu.domibus.api.validators.MessageIdWhiteListed;

import java.io.Serializable;

/**
 * @author Ion Perpegel
 * @since 4.1
 */

public class LatestIncomingMessageRequestRO implements Serializable {
    private String partyId;
    @MessageIdWhiteListed
    private String userMessageId;

    private String senderPartyId;

    public String getPartyId() {
        return partyId;
    }

    public void setPartyId(String partyId) {
        this.partyId = partyId;
    }

    public String getUserMessageId() {
        return userMessageId;
    }

    public void setUserMessageId(String userMessageId) {
        this.userMessageId = userMessageId;
    }

    public String getSenderPartyId() {
        return senderPartyId;
    }

    public void setSenderPartyId(String senderPartyId) {
        this.senderPartyId = senderPartyId;
    }
}
