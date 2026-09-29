package eu.domibus.core.crypto.spi.model;

/**
 * Encapsulates trust verification data and user message context for domain crypto SPI.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class TrustContext {

    protected TrustVerificationData trustVerificationData;
    protected UserMessageContext userMessageContext;

    public TrustContext() {
    }

    public TrustContext(TrustVerificationData trustVerificationData, UserMessageContext userMessageContext) {
        this.trustVerificationData = trustVerificationData;
        this.userMessageContext = userMessageContext;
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
}
