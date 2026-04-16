package eu.domibus.api.model;

/**
 * MSH (Message Service Handler) role in AS4 message exchange for internal MSH/core model contracts.
 * Indicates whether this MSH is acting as sender/originator or receiver/destination
 * for the current processing flow.
 */
public enum MSHRole {
    /**
     * This MSH is sending/originating the message.
     * The message is transmitted from this gateway to another AS4 endpoint.
     */
    SENDING,

    /**
     * This MSH is receiving/destination for the message.
     * The message is received by this gateway from another AS4 endpoint.
     */
    RECEIVING,
}
