package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.phase.Phase;

/**
 * Validates the signed and encrypted parts of an incoming message once WSS4J has verified it, see
 * {@link VerifiedSecurityPartsValidator}.
 * <p>
 * One instance is created for each message by the interceptor that adds {@code WSS4JInInterceptor} to the chain
 * ({@link SetPolicyInServerInterceptor} for received requests, {@link SetPolicyInClientInterceptor} for responses), and
 * carries the security profile the message is verified with. It runs in a phase later than {@code PRE_PROTOCOL}, so
 * always after {@code WSS4JInInterceptor} whatever the order in which the interceptors were added to the chain, and
 * before the endpoint or the client processes the message.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityPartsInterceptor extends AbstractSoapInterceptor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(VerifiedSecurityPartsInterceptor.class);

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator;

    private final SecurityProfileConfiguration securityProfileConfiguration;

    /**
     * @param verifiedSecurityPartsValidator the validator of the parts WSS4J verified and decrypted
     * @param securityProfileConfiguration   the security profile the message is verified with
     */
    public VerifiedSecurityPartsInterceptor(VerifiedSecurityPartsValidator verifiedSecurityPartsValidator,
                                            SecurityProfileConfiguration securityProfileConfiguration) {
        super(Phase.POST_PROTOCOL);
        this.verifiedSecurityPartsValidator = verifiedSecurityPartsValidator;
        this.securityProfileConfiguration = securityProfileConfiguration;
    }

    /**
     * Rejects the message when a part that must be signed or encrypted was not verified or decrypted by WSS4J.
     *
     * @throws Fault carrying the ebMS error of the rejected message
     */
    @Override
    public void handleMessage(final SoapMessage message) throws Fault {
        final String messageId = LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID);
        try {
            verifiedSecurityPartsValidator.validateVerifiedParts(message, securityProfileConfiguration, messageId);
        } catch (EbMS3Exception e) {
            LOG.debug("The message is rejected after WS-Security verification", e);
            throw new Fault(e);
        }
    }
}
