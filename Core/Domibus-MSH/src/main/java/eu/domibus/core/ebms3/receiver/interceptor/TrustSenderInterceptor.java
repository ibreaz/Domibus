package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.str.STRParser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.apache.wss4j.common.ConfigurationConstants.SIG_SUBJECT_CERT_CONSTRAINTS;

/**
 * Intercepts a message to verify the sender certificate is valid and not revoked, and publishes that certificate for
 * the sender authorization.
 * Useful info on this topic are here: http://tldp.org/HOWTO/SSL-Certificates-HOWTO/x64.html
 * <p>
 * The sender certificate is the one WSS4J verified the message signature with; it is never read from the raw SOAP
 * envelope, where an extra security token could pass for it. Likewise, a message is without security when WSS4J
 * verified no signature for it, not when a reading of the envelope finds no security header: the two can differ, for
 * instance on the attribute that addresses the header, which is not the same in SOAP 1.1 and in SOAP 1.2. This
 * interceptor runs before {@code WSS4JInInterceptor} to decide whether the trust verification is enabled for the
 * message and to configure WSS4J, and schedules {@link VerifiedSenderCertificateInterceptor} to validate the certificate
 * once WSS4J has processed the message.
 *
 * @author Martini Federico
 * @author Cosmin Baciu
 * @since 3.3
 */
@Service
public class TrustSenderInterceptor extends AbstractSoapInterceptor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TrustSenderInterceptor.class);

    public static final String COULD_NOT_EXTRACT_THE_CERTIFICATE_ALIAS_FROM_CERTIFICATE_CHAIN = "Could not extract the certificate alias from certificate chain";
    public static final String COULD_NOT_RETRIEVE_ALIAS_FROM_CRYPTO_PROVIDER = "Could not retrieve alias from crypto provider";
    public static final String NOT_X509_CERTIFICATE = "Not an X509 certificate";

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected Wss4JMultiDomainCryptoProvider crypto;

    @Autowired
    private CertificateService certificateService;

    @Autowired
    private VerifiedSecurityResultsProvider verifiedSecurityResultsProvider;

    @Autowired
    protected PModeProvider pModeProvider;


    public TrustSenderInterceptor() {
        super(Phase.PRE_PROTOCOL);
        // This interceptor runs before WSS4J because it prepares the verification: it decides whether the sender must be
        // verified and sets the certificate subject constraint that WSS4J applies for dynamic receivers. It validates
        // nothing itself, and reads nothing from the envelope; the certificate is validated after WSS4J, by
        // VerifiedSenderCertificateInterceptor.
        addBefore(WSS4JInInterceptor.class.getName());
    }

    /**
     * Decides whether the trust verification is enabled for the message and, if so, schedules the verification of the
     * sender certificate for after WSS4J has processed the message. Whether the message is secured at all is only known
     * then, and is decided in that later step.
     *
     * @param message the incoming CXF soap message to handle
     */
    @Override
    public void handleMessage(final SoapMessage message) throws Fault {
        Boolean inbound = (Boolean) message.get(MSHDispatcher.MESSAGE_INBOUND);
        MessageType messageTypeIn = (MessageType) message.get(MSHDispatcher.MESSAGE_TYPE_IN);
        String messageId = (String) message.getExchange().get(UserMessage.MESSAGE_ID_CONTEXT_PROPERTY);

        boolean isPullSignalMessage = false;
        if (messageTypeIn != null && messageTypeIn.equals(MessageType.SIGNAL_MESSAGE)) {
            LOG.debug("Pull Signal Message");
            isPullSignalMessage = true;
        }

        boolean isSynchronousSignal = false;
        if (BooleanUtils.isTrue(inbound) && !MessageType.USER_MESSAGE.equals(messageTypeIn)) {
            LOG.debug("Synchronous Signal Message");
            isSynchronousSignal = true;
        }

        String senderPartyName;
        String receiverPartyName;
        if (isPullSignalMessage) {
            senderPartyName = getReceiverPartyName(message);
            receiverPartyName = getSenderPartyName(message);
        } else {
            senderPartyName = getSenderPartyName(message);
            receiverPartyName = getReceiverPartyName(message);
        }

        LOG.debug("Message intercepted. inbound:[{}], messageTypeIn:[{}], messageId:[{}], senderPartyName:[{}], receiverPartyName:[{}]", inbound, messageTypeIn, messageId, senderPartyName, receiverPartyName);

        if (isSynchronousSignal && BooleanUtils.isFalse(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING))) {
            LOG.debug("No trust verification of sending certificate for synchronous signal message ");
            return;
        }
        if ((!isSynchronousSignal) && BooleanUtils.isFalse(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING))) {
            LOG.warn("No trust verification of sending certificate for a User Message when using Push/Pull or a Signal Acknowledgement (NRR) when using Pull");
            return;
        }

        //set the regex validation for the leaf certificate in case dynamic receiver is used
        setDynamicReceiverCertSubjectExpression(message, messageTypeIn, senderPartyName);

        // Whether the message is secured, and with which certificate, is what WSS4J establishes, so neither is known
        // yet. Adding the second interceptor to the chain does not run it now: CXF runs it in its own, later phase,
        // after WSS4J has processed the message.
        VerifiedSenderCertificateInterceptor verifiedSenderCertificateInterceptor = new VerifiedSenderCertificateInterceptor(senderPartyName, isPullSignalMessage, messageId);
        message.getInterceptorChain().add(verifiedSenderCertificateInterceptor);
    }

    /**
     * Second step of the sender certificate verification: validates the certificate WSS4J verified the message
     * signature with, or records that the message has no security when WSS4J verified no signature. It is added to the
     * interceptor chain of a message by {@link TrustSenderInterceptor} when the trust verification is enabled for the
     * message, and carries what that first step established about the message.
     * <p>
     * It runs in a phase later than {@code PRE_PROTOCOL}, so always after {@code WSS4JInInterceptor} whatever the order
     * in which the interceptors were added to the chain, and before the endpoint or client reads the published
     * certificate.
     *
     * @author Cosmin Baciu
     * @since 5.2.3
     */
    protected class VerifiedSenderCertificateInterceptor extends AbstractSoapInterceptor {

        private final String senderPartyName;

        private final boolean pullSignalMessage;

        private final String messageId;

        /**
         * @param senderPartyName   the PMode name of the party expected to have sent the message, used for reporting
         * @param pullSignalMessage whether the message is a signal received by the MSH endpoint for a pull exchange
         * @param messageId         the id of the message being processed, used for reporting; may be null
         */
        protected VerifiedSenderCertificateInterceptor(String senderPartyName, boolean pullSignalMessage, String messageId) {
            super(Phase.POST_PROTOCOL);
            this.senderPartyName = senderPartyName;
            this.pullSignalMessage = pullSignalMessage;
            this.messageId = messageId;
        }

        @Override
        public void handleMessage(final SoapMessage message) throws Fault {
            validateVerifiedSenderCertificate(message, senderPartyName, pullSignalMessage, messageId);
        }
    }

    /**
     * Validates the certificate WSS4J verified the message signature with, and publishes its chain on the message for
     * the sender authorization. Must run after {@code WSS4JInInterceptor}.
     * <p>
     * A message for which WSS4J verified no signature is a message without security: it has no sender certificate to
     * validate, and it is published as such, so that its sender is not authorized. This is decided here, on WSS4J's
     * result, and not on whether a security header is found in the envelope. Whether a message may come without a
     * signature is not decided here: WSS4J and {@code VerifiedSecurityPartsValidator} reject an unsigned message where
     * the security profile requires a signature.
     * <p>
     * The message is rejected when WSS4J verified more than one signature (the sender would be ambiguous: one signature
     * could cover the message while another carries the identity), when the signature was not made with a certificate,
     * or when the certificate is not valid or has been revoked.
     *
     * @param message             the incoming CXF soap message, already processed by WSS4J
     * @param senderPartyName     the PMode name of the party expected to have sent the message, used for reporting
     * @param isPullSignalMessage whether the message is a signal received by the MSH endpoint for a pull exchange
     * @param messageId           the id of the message being processed, used for reporting; may be null
     * @throws Fault with ebMS error EBMS_0101 when the message is rejected
     */
    protected void validateVerifiedSenderCertificate(final SoapMessage message, String senderPartyName, boolean isPullSignalMessage, String messageId) {
        final List<WSSecurityEngineResult> verifiedSignatureResults = verifiedSecurityResultsProvider.getVerifiedSignatureResults(message);
        if (verifiedSignatureResults.isEmpty()) {
            LOG.debug("WSS4J verified no signature for the message: it has no security, so there is no sender certificate to verify");
            message.put(CertificateExchangeType.getKey(), CertificateExchangeType.NONE.name());
            return;
        }
        final WSSecurityEngineResult verifiedSignatureResult = getSingleVerifiedSignatureResult(verifiedSignatureResults, senderPartyName, messageId);
        final List<X509Certificate> certificateChain = verifiedSecurityResultsProvider.getSigningCertificateChain(verifiedSignatureResult);
        if (certificateChain.isEmpty()) {
            LOG.error("Cannot receive message: the signature of the message from sender [{}] was not made with a certificate", senderPartyName);
            throw senderNotAuthenticatedFault("The message is not signed with a certificate: sender [" + senderPartyName + "] cannot be identified", messageId);
        }
        final CertificateExchangeType certificateExchangeType = getCertificateExchangeType(verifiedSignatureResult);
        addSerializedCertificateToMessage(message, certificateChain, certificateExchangeType);

        LOG.debug("Validating sender certificate for party [{}]", senderPartyName);
        if (!checkCertificateValidity(certificateChain, senderPartyName, isPullSignalMessage)) {
            throw senderNotAuthenticatedFault("Sender [" + senderPartyName + "] certificate is not valid or has been revoked", messageId);
        }
    }

    /**
     * Returns the result of the one signature WSS4J verified on the message.
     *
     * @param verifiedSignatureResults the results of the signatures WSS4J verified on the message; not empty
     * @throws Fault with ebMS error EBMS_0101 when WSS4J verified more than one signature
     */
    private WSSecurityEngineResult getSingleVerifiedSignatureResult(final List<WSSecurityEngineResult> verifiedSignatureResults, String senderPartyName, String messageId) {
        if (verifiedSignatureResults.size() > 1) {
            LOG.error("Cannot receive message: [{}] signatures were verified, so the certificate of sender [{}] is ambiguous", verifiedSignatureResults.size(), senderPartyName);
            throw senderNotAuthenticatedFault("The message has more than one signature: sender [" + senderPartyName + "] cannot be identified", messageId);
        }
        return verifiedSignatureResults.get(0);
    }

    /**
     * Tells how the verified signature referenced its certificate, for the key identifiers a sender can be configured
     * with:
     * <ul>
     *   <li>DirectReference, with or without PKIPath: the certificate (or its whole chain) travels in the message as a
     *       binary security token, reported as {@code BINARY_SECURITY_TOKEN};</li>
     *   <li>IssuerSerial and SKIKeyIdentifier: the message only names the certificate and WSS4J resolves it from the
     *       truststore, reported as {@code KEY_INFO}.</li>
     * </ul>
     * This is only a label: in every case the certificate itself is taken from WSS4J's verification result, and the
     * authorization only needs to know that a certificate was exchanged.
     */
    private CertificateExchangeType getCertificateExchangeType(WSSecurityEngineResult verifiedSignatureResult) {
        final Object referenceType = verifiedSignatureResult.get(WSSecurityEngineResult.TAG_X509_REFERENCE_TYPE);
        if (STRParser.REFERENCE_TYPE.DIRECT_REF == referenceType) {
            return CertificateExchangeType.BINARY_SECURITY_TOKEN;
        }
        return CertificateExchangeType.KEY_INFO;
    }

    private Fault senderNotAuthenticatedFault(String errorMessage, String messageId) {
        return new Fault(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0101)
                .message(errorMessage)
                .refToMessageId(messageId)
                .mshRole(MSHRole.RECEIVING)
                .build());
    }

    /**
     * When this property is not empty Domibus will verify before receiving a message using dynamic discovery receiver, that the subject of the sender's certificate matches the regular expression when only issuer chain is added to truststore
     * A string separated comma(,) of regular expressions which will be applied to the subject DN of the certificate used for signature validation, after trust verification of the certificate chain associated with the certificate.
     */
    protected void setDynamicReceiverCertSubjectExpression(SoapMessage message, MessageType messageTypeIn, String senderPartyName) {
        final String propertyName = DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION;
        String dynamicReceiverCertSubjectExpression = domibusPropertyProvider.getProperty(propertyName);
        if (StringUtils.isBlank(dynamicReceiverCertSubjectExpression)) {
            LOG.debug("[{}] is empty, verification is disabled.", propertyName);
            return;
        }
        if (!MessageType.USER_MESSAGE.equals(messageTypeIn)) {
            LOG.debug("Only a user message received by the MSH endpoint can come from a dynamic receiver, [{}] is not applied.", propertyName);
            return;
        }
        if (BooleanUtils.isFalse(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY))) {
            LOG.debug("Dynamic discovery is not enabled, [{}] is not applied.", propertyName);
            return;
        }
        if (!pModeProvider.isDynamicParty(senderPartyName)) {
            LOG.debug("Sender party [{}] was not discovered dynamically, [{}] is not applied.", senderPartyName, propertyName);
            return;
        }
        LOG.debug("Setting value for property [{}] to [{}]", propertyName, dynamicReceiverCertSubjectExpression);

        message.put(SIG_SUBJECT_CERT_CONSTRAINTS, dynamicReceiverCertSubjectExpression);
    }

    protected String getCertificateAlias(Certificate leafCertificate) throws CertificateException {
        if (!(leafCertificate instanceof X509Certificate x509Cert)) {
            throw new CertificateException(NOT_X509_CERTIFICATE);
        }
        // Try to get alias from the crypto provider
        try {
            String alias = crypto.getX509Identifier(x509Cert);
            LOG.debug("Retrieved alias from crypto provider: [{}]", alias);
            return alias;
        } catch (Exception e) {
            // getSubjectDN is now replaced with getSubjectX500Principal since jdk 16
            LOG.debug("Could not retrieve alias with Subject DN: [{}] from crypto provider: ",x509Cert.getSubjectX500Principal().getName(),e);
            throw new CertificateException(COULD_NOT_RETRIEVE_ALIAS_FROM_CRYPTO_PROVIDER);
        }
    }

    protected String getAliasBasedOnCertificateChain(List<? extends Certificate> certificateChain) throws CertificateException {
        try {
            // Extract the leaf certificate from the chain
            Certificate leafCertificate = certificateService.extractLeafCertificateFromChain(certificateChain);
            return getCertificateAlias(leafCertificate);
        } catch (Exception e) {
            throw new CertificateException(COULD_NOT_EXTRACT_THE_CERTIFICATE_ALIAS_FROM_CERTIFICATE_CHAIN);
        }
    }

    protected Boolean checkCertificateValidity(List<? extends Certificate> certificateChain, String sender, boolean isPullMessage) {
        if (domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)) {
            LOG.debug("Validating sender certificate chain on receiving [{}]", certificateChain);
            String alias = null;
            try {
                alias = getAliasBasedOnCertificateChain(certificateChain);
            } catch (CertificateException e) {
                LOG.error("Error obtaining certificate alias for sender {}", sender, e);
            }
            try {
                if(StringUtils.isNotBlank(sender)) {
                    LOG.debug("Validating sender certificate chain on receiving.  [sender:{}], [certificateAlias:{}], [certificateChain:{}]", sender, alias, certificateChain);
                } else {
                    LOG.debug("Validating sender certificate chain on receiving.  [certificateAlias:{}], [certificateChain:{}]", alias, certificateChain);
                }

                if (!certificateService.isCertificateChainValid(certificateChain)) {
                    LOG.error("Cannot receive message: sender [{}] certificate [{}] is not valid or it has been revoked", sender, alias);
                    return false;
                }
                LOG.debug("[Pull:{}] - Sender [{}] certificate [{}] exists and is valid", isPullMessage, sender, alias);
            } catch (DomibusCertificateException dce) {
                LOG.error("Could not verify if the certificate chain is valid for alias [{}]", alias, dce);
                return false;
            }
        }
        return true;
    }

    private String getSenderPartyName(SoapMessage message) {
        MessageExchangeConfiguration exchangeConfig = getMessageExchangeConfiguration(message);
        return exchangeConfig == null ? null : exchangeConfig.getSenderParty();
    }

    private String getReceiverPartyName(SoapMessage message) {
        MessageExchangeConfiguration exchangeConfig = getMessageExchangeConfiguration(message);
        return exchangeConfig == null ? null : exchangeConfig.getReceiverParty();
    }

    private MessageExchangeConfiguration getMessageExchangeConfiguration(SoapMessage message) {
        String pmodeKey = (String) message.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY);
        return StringUtils.isBlank(pmodeKey) ? null : MessageExchangeConfiguration.fromPmodeKey(pmodeKey);
    }

    /**
     * Publishes the certificate chain of the sender on the message, from where it is handed to the endpoint or client
     * for the sender authorization.
     */
    private void addSerializedCertificateToMessage(SoapMessage msg, final List<? extends Certificate> certificateChain, CertificateExchangeType certificateExchangeType) {
        msg.put(CertificateExchangeType.getKey(), certificateExchangeType.name());
        final String chain = certificateService.serializeCertificateChainIntoPemFormat(certificateChain);
        msg.put(CertificateExchangeType.getValue(), chain);
    }

}
