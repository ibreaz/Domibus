package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.receiver.interceptor.VerifiedSecurityResultsProvider;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.xml.soap.SOAPBody;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.message.Attachment;
import org.apache.cxf.message.MessageUtils;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.common.util.AttachmentUtils;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates, after WS-Security verification, that the parts of an incoming message which the security profile requires
 * to be signed and encrypted are the parts WSS4J actually verified and decrypted.
 * <p>
 * {@link SignaturePartsValidator} and {@link EncryptionPartsValidator} run before WSS4J and read the raw envelope: they
 * reject malformed messages early, but an envelope can satisfy them with signature or encryption elements that WSS4J
 * never processes. The decision is therefore taken here, on WSS4J's results:
 * <ul>
 *   <li>the envelope is a SOAP 1.2 envelope, the SOAP version of AS4: CXF also accepts a SOAP 1.1 envelope on the
 *       SOAP 1.2 endpoint, and WSS4J then processes it with the SOAP 1.1 rules. In such an envelope the rules below
 *       would not bind the real message: the profile names the SOAP 1.2 body as a part to sign, which an element merely
 *       named like it would satisfy, and the security header is addressed with another attribute than in SOAP 1.2;</li>
 *   <li>the envelope has exactly one {@code eb:Messaging} element, and it is a SOAP header block;</li>
 *   <li>exactly one signature was verified, and it covers every configured element (for instance {@code eb:Messaging}
 *       and {@code soap:Body}) and every attachment. A configured SOAP header must be covered when the message carries
 *       it, as the Split and Join {@code MessageFragment} header of a fragment message;</li>
 *   <li>every part that must be encrypted was decrypted by WSS4J.</li>
 * </ul>
 * Elements are matched by identity with the elements WSS4J protected, and attachments by their content id, so a part is
 * accepted only if it is the very one WSS4J verified or decrypted.
 * <p>
 * An ebMS error returned as the response to a request does not have to be secured: the party reporting it may be unable
 * to sign, for instance when the error is about security. Such an error that WSS4J verified no signature for, whether it
 * comes as an error signal or as a SOAP fault, therefore has no signed or encrypted parts to validate and is not rejected
 * here. It identifies no sender, so nothing that needs an authenticated sender may be decided on it. When an error is
 * signed, its signature must cover the configured parts like any other signature, so that the signer can be relied upon.
 * A message received as a request is always validated.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service
public class VerifiedSecurityPartsValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(VerifiedSecurityPartsValidator.class);

    private static final String CONTENT_PART = "Content";

    private final VerifiedSecurityResultsProvider verifiedSecurityResultsProvider;

    private final MessageSecurityPartsParser messageSecurityPartsParser;

    private final MessageUtil messageUtil;

    public VerifiedSecurityPartsValidator(VerifiedSecurityResultsProvider verifiedSecurityResultsProvider,
                                          MessageSecurityPartsParser messageSecurityPartsParser,
                                          MessageUtil messageUtil) {
        this.verifiedSecurityResultsProvider = verifiedSecurityResultsProvider;
        this.messageSecurityPartsParser = messageSecurityPartsParser;
        this.messageUtil = messageUtil;
    }

    /**
     * Validates the signed and encrypted parts of the message against WSS4J's results. Must be called after
     * {@code WSS4JInInterceptor} has processed the message.
     *
     * @param message                      the incoming CXF message
     * @param securityProfileConfiguration the security profile the message was verified with
     * @param messageId                    the id of the message, used for reporting; may be null
     * @throws EbMS3Exception with error EBMS_0009 when the envelope is not a SOAP 1.2 envelope or does not have exactly
     *                        one {@code eb:Messaging} header block, or EBMS_0103 when a required part was not verified
     *                        or decrypted by WSS4J
     */
    public void validateVerifiedParts(SoapMessage message, SecurityProfileConfiguration securityProfileConfiguration, String messageId) throws EbMS3Exception {
        final SOAPMessage soapMessage = message.getContent(SOAPMessage.class);
        if (soapMessage == null) {
            LOG.error("Cannot validate the verified security parts of message [{}]: the SOAP message is not available", messageId);
            throw buildException("The SOAP message is not available to validate its signed and encrypted parts", messageId);
        }
        final Element soapEnvelope = getSoapEnvelope(soapMessage, messageId);
        validateSoapVersion(soapEnvelope, messageId);

        final Element messagingElement = messageUtil.getSingleMessagingElement(soapEnvelope);
        if (messagingElement == null) {
            LOG.debug("The SOAP envelope has no eb:Messaging header: there are no ebMS parts to validate");
            return;
        }

        if (isUnsecuredError(message, soapMessage, messagingElement)) {
            LOG.debug("Message [{}] is an ebMS error without a verified signature: there are no signed or encrypted parts to validate", messageId);
            return;
        }

        validateSignedParts(message, soapEnvelope, securityProfileConfiguration, messageId);
        validateDecryptedParts(message, soapEnvelope, securityProfileConfiguration, messageId);
    }

    /**
     * Requires the envelope to be a SOAP 1.2 envelope.
     *
     * @throws EbMS3Exception with error EBMS_0009 when the envelope is of another SOAP version
     */
    private void validateSoapVersion(Element soapEnvelope, String messageId) throws EbMS3Exception {
        final String soapEnvelopeNamespace = soapEnvelope.getNamespaceURI();
        if (WSConstants.URI_SOAP12_ENV.equals(soapEnvelopeNamespace)) {
            return;
        }
        LOG.error("Message [{}]: the SOAP envelope has the namespace [{}]; only SOAP 1.2 envelopes are accepted", messageId, soapEnvelopeNamespace);
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0009)
                .message("The SOAP envelope is not a SOAP 1.2 envelope")
                .refToMessageId(StringUtils.defaultIfBlank(messageId, "unknown"))
                .mshRole(MSHRole.RECEIVING)
                .build();
    }

    /**
     * Requires the one signature WSS4J verified to cover the configured elements and, when required, every attachment.
     */
    protected void validateSignedParts(SoapMessage message, Element soapEnvelope,
                                       SecurityProfileConfiguration securityProfileConfiguration, String messageId) throws EbMS3Exception {
        if (!securityProfileConfiguration.isSignatureEnabled()) {
            LOG.debug("Signed parts validation skipped because signature is disabled for security profile [{}]", securityProfileConfiguration.getSecurityProfile());
            return;
        }
        final MessageSecurityParts signatureParts = securityProfileConfiguration.getSignatureInSignedParts();
        if (signatureParts == null) {
            LOG.debug("Signature parts configuration is empty for security profile [{}]", securityProfileConfiguration.getSecurityProfile());
            return;
        }

        final List<WSSecurityEngineResult> verifiedSignatureResults = verifiedSecurityResultsProvider.getVerifiedSignatureResults(message);
        if (verifiedSignatureResults.isEmpty()) {
            LOG.error("Message [{}] must be signed but WSS4J verified no signature", messageId);
            throw buildException("The message is not signed", messageId);
        }
        if (verifiedSignatureResults.size() > 1) {
            // With two signatures, one could cover the header while the other covers the payloads or carries the identity.
            LOG.error("Message [{}] has [{}] verified signatures; exactly one must cover all the required parts", messageId, verifiedSignatureResults.size());
            throw buildException("The message has more than one signature", messageId);
        }
        final WSSecurityEngineResult verifiedSignatureResult = verifiedSignatureResults.get(0);
        final List<WSDataRef> signedDataReferences = verifiedSecurityResultsProvider.getSignedDataReferences(verifiedSignatureResult);

        for (ElementPart elementPart : signatureParts.getElementParts()) {
            final List<Element> elements = findPartElements(soapEnvelope, elementPart, "signature", messageId);
            for (Element element : elements) {
                if (!isProtectedElement(element, signedDataReferences, null)) {
                    LOG.error("Message [{}]: [{}] is not covered by the verified signature", messageId, elementPart.getFormatted());
                    throw buildException("Required signature part not signed: {" + elementPart.getNamespace() + "}" + elementPart.getLocalName(), messageId);
                }
            }
        }

        if (signatureParts.isAttachmentsRequired()) {
            validateAttachmentsProtected(message.getAttachments(), signedDataReferences, "Attachment not signed: ", messageId);
        }
    }

    /**
     * Requires every part that must be encrypted to have been decrypted by WSS4J.
     */
    protected void validateDecryptedParts(SoapMessage message, Element soapEnvelope,
                                          SecurityProfileConfiguration securityProfileConfiguration, String messageId) throws EbMS3Exception {
        if (!securityProfileConfiguration.isEncryptionEnabled()) {
            LOG.debug("Encrypted parts validation skipped because encryption is disabled for security profile [{}]", securityProfileConfiguration.getSecurityProfile());
            return;
        }
        final String encryptionPartsRawValue = securityProfileConfiguration.getEncryptionInEncryptionParts();
        if (StringUtils.isBlank(encryptionPartsRawValue)) {
            LOG.debug("Encryption parts configuration is empty for security profile [{}]", securityProfileConfiguration.getSecurityProfile());
            return;
        }
        final MessageSecurityParts encryptionParts = messageSecurityPartsParser.parseMessageParts(encryptionPartsRawValue);
        if (encryptionParts == null) {
            LOG.debug("Encryption parts configuration is empty for security profile [{}]", securityProfileConfiguration.getSecurityProfile());
            return;
        }

        final List<WSDataRef> decryptedDataReferences = verifiedSecurityResultsProvider.getDecryptedDataReferences(message);

        for (ElementPart elementPart : encryptionParts.getElementParts()) {
            final boolean contentEncrypted = CONTENT_PART.equalsIgnoreCase(elementPart.getPrefix());
            final List<Element> elements = findPartElements(soapEnvelope, elementPart, "encrypted", messageId);
            for (Element element : elements) {
                if (!isProtectedElement(element, decryptedDataReferences, contentEncrypted)) {
                    LOG.error("Message [{}]: [{}] was not decrypted by WSS4J", messageId, elementPart.getFormatted());
                    throw buildException("Required encrypted part not encrypted: {" + elementPart.getNamespace() + "}" + elementPart.getLocalName(), messageId);
                }
            }
        }

        if (encryptionParts.isAttachmentsRequired()) {
            validateAttachmentsProtected(message.getAttachments(), decryptedDataReferences, "Attachment not encrypted: ", messageId);
        }
    }

    /**
     * Returns the elements a configured part designates: the SOAP body, or the SOAP header blocks, with the part's name.
     * Only direct children of the envelope and of its header qualify, since these are the message parts WS-Security
     * protects.
     * <p>
     * The SOAP body is a part of every message, and so is the {@code eb:Messaging} header, which the message is known
     * to carry when its parts are validated. Any other SOAP header is a part of the messages that carry it: the Split
     * and Join {@code MessageFragment} header, for instance, is only present in a fragment message. A message that does
     * not carry such a header has no such part to validate. A message that carries an element of that name anywhere
     * else than as a header block is rejected: a signed header moved into another element would otherwise still be
     * covered by the signature while no longer being read as a header, which would hide it from the processing.
     *
     * @return the elements of the part; empty when the part is a header the message does not carry
     * @throws EbMS3Exception when the envelope has no body, or has an element with the name of a header part that is
     *                        not a SOAP header block
     */
    private List<Element> findPartElements(Element soapEnvelope, ElementPart elementPart, String partKind, String messageId) throws EbMS3Exception {
        if (elementPart.isSoapBody()) {
            final List<Element> bodyElements = DOMUtils.getChildrenWithName(soapEnvelope, elementPart.getNamespace(), elementPart.getLocalName());
            if (bodyElements.isEmpty()) {
                LOG.error("Message [{}]: the required {} part [{}] is not the SOAP body of the envelope", messageId, partKind, elementPart.getFormatted());
                throw buildException("Required " + partKind + " part not found in SOAP envelope: {" + elementPart.getNamespace() + "}" + elementPart.getLocalName(), messageId);
            }
            return bodyElements;
        }

        final List<Element> headerBlocks = new ArrayList<>();
        final Element soapHeader = DOMUtils.getFirstChildWithName(soapEnvelope, soapEnvelope.getNamespaceURI(), "Header");
        if (soapHeader != null) {
            headerBlocks.addAll(DOMUtils.getChildrenWithName(soapHeader, elementPart.getNamespace(), elementPart.getLocalName()));
        }
        final int occurrencesInEnvelope = soapEnvelope.getElementsByTagNameNS(elementPart.getNamespace(), elementPart.getLocalName()).getLength();
        if (occurrencesInEnvelope > headerBlocks.size()) {
            LOG.error("Message [{}]: [{}] occurs [{}] times in the envelope but only [{}] times as a SOAP header block", messageId, elementPart.getFormatted(), occurrencesInEnvelope, headerBlocks.size());
            throw buildException("Required " + partKind + " part is not a SOAP header block: {" + elementPart.getNamespace() + "}" + elementPart.getLocalName(), messageId);
        }
        if (headerBlocks.isEmpty()) {
            LOG.debug("Message [{}] does not carry the header [{}]: there is no such {} part to validate", messageId, elementPart.getFormatted(), partKind);
        }
        return headerBlocks;
    }

    /**
     * Tells whether the element is one that WSS4J protected, by identity with the elements of the data references.
     *
     * @param content for encryption, whether the content of the element (true) or the element itself (false) must have
     *                been encrypted; {@code null} when it does not matter, as for a signature
     */
    private boolean isProtectedElement(Element element, List<WSDataRef> dataReferences, Boolean content) {
        for (WSDataRef dataReference : dataReferences) {
            final Node protectedElement = DOMUtils.getDomElement(dataReference.getProtectedElement());
            if (protectedElement == element && (content == null || content == dataReference.isContent())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Requires every attachment of the message to be among the attachments WSS4J protected.
     */
    private void validateAttachmentsProtected(Collection<Attachment> attachments, List<WSDataRef> dataReferences,
                                              String errorMessagePrefix, String messageId) throws EbMS3Exception {
        if (CollectionUtils.isEmpty(attachments)) {
            LOG.debug("No attachments found; skipping attachment validation");
            return;
        }
        // The content ids are collected once: looking every attachment up in the list of references would take a time
        // that grows with the square of the number of attachments.
        final Set<String> protectedAttachmentIds = getProtectedAttachmentIds(dataReferences);
        for (Attachment attachment : attachments) {
            if (!isProtectedAttachment(attachment, protectedAttachmentIds)) {
                LOG.error("Message [{}]: attachment [{}] is not among the attachments WSS4J processed", messageId, attachment.getId());
                throw buildException(errorMessagePrefix + attachment.getId(), messageId);
            }
        }
    }

    /**
     * Returns the content ids of the attachments WSS4J protected. The content id of a data reference is decoded the way
     * WSS4J decodes it to fetch the attachment, so that an attachment is compared with the one WSS4J really processed.
     *
     * @param dataReferences the references to the parts WSS4J verified or decrypted
     * @return the content ids of the protected attachments; empty when the references name no attachment
     */
    private Set<String> getProtectedAttachmentIds(List<WSDataRef> dataReferences) {
        final Set<String> protectedAttachmentIds = new HashSet<>();
        for (WSDataRef dataReference : dataReferences) {
            if (!dataReference.isAttachment()) {
                continue;
            }
            try {
                final String protectedAttachmentId = AttachmentUtils.getAttachmentId(dataReference.getWsuId());
                protectedAttachmentIds.add(protectedAttachmentId);
            } catch (WSSecurityException e) {
                LOG.debug("Ignoring attachment reference [{}] which is not a content id", dataReference.getWsuId(), e);
            }
        }
        return protectedAttachmentIds;
    }

    /**
     * Tells whether the attachment is one that WSS4J protected.
     */
    private boolean isProtectedAttachment(Attachment attachment, Set<String> protectedAttachmentIds) {
        if (StringUtils.isBlank(attachment.getId())) {
            LOG.debug("An attachment without Content-ID cannot be referenced by a signature or an encryption");
            return false;
        }
        return protectedAttachmentIds.contains(attachment.getId());
    }

    /**
     * Tells whether the message is an ebMS error received as a response and for which WSS4J verified no signature:
     * either a SOAP fault, which is reported to the sender as a failure and is never accepted as a receipt, or a
     * message whose ebMS header carries error signals only. A message received as a request is never exempted: its
     * sender must be authenticated.
     */
    private boolean isUnsecuredError(SoapMessage message, SOAPMessage soapMessage, Element messagingElement) {
        if (!MessageUtils.isRequestor(message)) {
            return false;
        }
        if (!verifiedSecurityResultsProvider.getVerifiedSignatureResults(message).isEmpty()) {
            return false;
        }
        return isSoapFault(soapMessage) || messageUtil.containsOnlyErrorSignals(messagingElement);
    }

    /**
     * Tells whether the body of the message is a SOAP fault. Received as a response without a security header, it is
     * the one unsigned message WSS4J itself accepts when a signature is required.
     */
    private boolean isSoapFault(SOAPMessage soapMessage) {
        try {
            final SOAPBody soapBody = soapMessage.getSOAPBody();
            return soapBody != null && soapBody.hasFault();
        } catch (SOAPException e) {
            LOG.warn("Could not read the SOAP body to tell whether the message is a SOAP fault", e);
            return false;
        }
    }

    /**
     * Returns the DOM element of the SOAP envelope that WSS4J processed, so that its children can be compared by identity
     * with the elements WSS4J protected.
     */
    private Element getSoapEnvelope(SOAPMessage soapMessage, String messageId) throws EbMS3Exception {
        try {
            return (Element) DOMUtils.getDomElement(soapMessage.getSOAPPart().getEnvelope());
        } catch (SOAPException e) {
            LOG.error("Could not read the SOAP envelope of message [{}]", messageId, e);
            throw buildException("The SOAP envelope could not be read to validate its signed and encrypted parts", messageId);
        }
    }

    private EbMS3Exception buildException(String message, String messageId) {
        return EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0103)
                .message(message)
                .refToMessageId(StringUtils.defaultIfBlank(messageId, "unknown"))
                .mshRole(MSHRole.RECEIVING)
                .build();
    }
}
