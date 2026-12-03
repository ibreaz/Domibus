package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.interceptor.VerifiedSecurityResultsProvider;
import eu.domibus.core.util.MessageUtil;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import org.apache.cxf.attachment.AttachmentImpl;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.message.Attachment;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for security findings F1 and F3 at {@link VerifiedSecurityPartsValidator}: what must be signed and
 * encrypted is decided on what WSS4J verified and decrypted, not on what the raw envelope contains.
 * <p>
 * The envelopes of {@code dataset/as4/security-findings/} are rejected as they are, since each carries a second
 * {@code eb:Messaging}. The other tests give the validator the results WSS4J would publish, to show each rule on its
 * own: a part is accepted only when it is the very element or attachment WSS4J protected. In particular an attachment
 * that WSS4J did not verify or did not decrypt is rejected whatever the envelope says about it. Real WSS4J signing and
 * decryption are exercised in {@code VerifiedSecurityPartsValidatorF1EndToEndWss4jTest} and
 * {@code EncryptionPartsValidatorF3EndToEndWss4jTest}.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityPartsValidatorF1F3Test {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String OTHER_NS = "urn:other";

    private static final String SIGNATURE_PARTS = "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    private static final String ENCRYPTION_PARTS = "{}cid:Attachments;";
    private static final String MESSAGE_ID = "message-id";

    private static final String GENUINE_ATTACHMENT_ID = "genuine-attachment";
    private static final String INJECTED_ATTACHMENT_ID = "plaintext-attachment";

    private static final String ENVELOPE =
            "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\" xmlns:other=\"" + OTHER_NS + "\">"
                    + "<soap:Header>"
                    + "<eb:Messaging><eb:UserMessage/></eb:Messaging>"
                    + "<other:Wrapper><other:Routing/></other:Wrapper>"
                    + "</soap:Header>"
                    + "<soap:Body/>"
                    + "</soap:Envelope>";

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator = new VerifiedSecurityPartsValidator(
            new VerifiedSecurityResultsProvider(),
            new MessageSecurityPartsParser(),
            new MessageUtil(null, null, null, null, null, null, null, null));

    @ParameterizedTest
    @ValueSource(strings = {"F1-signature-wrapping.xml", "F3-encryption-decoy.xml", "F4-wrapped-receipt.xml"})
    void attackEnvelopeWithASecondMessagingHeaderIsRejected(String envelopeFile) throws Exception {
        SOAPMessage soapMessage = toSoapMessage(loadEnvelope(envelopeFile));
        SoapMessage message = cxfMessage(soapMessage);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("more than one eb:Messaging"), "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void messageWhoseHeaderBodyAndAttachmentWereVerifiedAndDecryptedIsAccepted() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, GENUINE_ATTACHMENT_ID);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), attachmentReference(GENUINE_ATTACHMENT_ID));
        List<WSDataRef> decrypted = Collections.singletonList(attachmentReference(GENUINE_ATTACHMENT_ID));
        publishWss4jResults(message, signed, decrypted);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
    }

    /**
     * F1 with F3: the message carries two attachments, but WSS4J verified the signature over one of them only.
     */
    @Test
    void injectedAttachmentThatWss4jDidNotVerifyIsRejected() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, GENUINE_ATTACHMENT_ID, INJECTED_ATTACHMENT_ID);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), attachmentReference(GENUINE_ATTACHMENT_ID));
        List<WSDataRef> decrypted = Arrays.asList(attachmentReference(GENUINE_ATTACHMENT_ID), attachmentReference(INJECTED_ATTACHMENT_ID));
        publishWss4jResults(message, signed, decrypted);

        assertRejected(message, "Attachment not signed: " + INJECTED_ATTACHMENT_ID);
    }

    /**
     * F3: both attachments are signed, but WSS4J decrypted one of them only.
     */
    @Test
    void injectedAttachmentThatWss4jDidNotDecryptIsRejected() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, GENUINE_ATTACHMENT_ID, INJECTED_ATTACHMENT_ID);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)),
                attachmentReference(GENUINE_ATTACHMENT_ID), attachmentReference(INJECTED_ATTACHMENT_ID));
        List<WSDataRef> decrypted = Collections.singletonList(attachmentReference(GENUINE_ATTACHMENT_ID));
        publishWss4jResults(message, signed, decrypted);

        assertRejected(message, "Attachment not encrypted: " + INJECTED_ATTACHMENT_ID);
    }

    /**
     * A content id is matched the way WSS4J resolves it: the reference carries it URL-encoded.
     */
    @Test
    void attachmentWithAnEncodedContentIdReferenceIsAccepted() throws Exception {
        String attachmentId = "payload@domibus.eu";
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, attachmentId);
        WSDataRef encodedAttachmentReference = attachmentReference("payload%40domibus.eu");
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), encodedAttachmentReference);
        publishWss4jResults(message, signed, Collections.singletonList(encodedAttachmentReference));

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
    }

    /**
     * The signature covers an element that looks like the header but is another one: a copy placed elsewhere.
     */
    @Test
    void headerThatIsNotTheElementWss4jVerifiedIsRejected() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage);
        Element lookAlikeHeader = (Element) messagingOf(soapMessage).cloneNode(true);
        List<WSDataRef> signed = Arrays.asList(elementReference(lookAlikeHeader), elementReference(bodyOf(soapMessage)));
        publishWss4jResults(message, signed, Collections.emptyList());

        assertRejected(message, "Required signature part not signed: {" + EBMS_NS + "}Messaging");
    }

    /**
     * A security profile that signs and does not encrypt: the attachment must be covered by the verified signature, and
     * nothing has to have been decrypted. WSS4J publishes no decryption result for such a message.
     */
    @Test
    void signedPlaintextAttachmentIsAcceptedWhenTheSecurityProfileOnlySigns() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, GENUINE_ATTACHMENT_ID);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), attachmentReference(GENUINE_ATTACHMENT_ID));
        publishVerifiedSignature(message, signed);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureOnlyConfiguration(), MESSAGE_ID));
    }

    /**
     * Without encryption, the signature is all that protects the payloads: an attachment the verified signature does
     * not cover is rejected.
     */
    @Test
    void attachmentThatWss4jDidNotVerifyIsRejectedWhenTheSecurityProfileOnlySigns() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, GENUINE_ATTACHMENT_ID, INJECTED_ATTACHMENT_ID);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), attachmentReference(GENUINE_ATTACHMENT_ID));
        publishVerifiedSignature(message, signed);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureOnlyConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("Attachment not signed: " + INJECTED_ATTACHMENT_ID), "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * A configured header is a part of the messages that carry it: a message without it has no such part to validate.
     */
    @Test
    void messageThatDoesNotCarryAConfiguredHeaderIsAccepted() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)));
        publishWss4jResults(message, signed, Collections.emptyList());
        SecurityProfileConfiguration configuration = signatureAndEncryptionConfiguration();
        configuration.getSignatureInSignedParts().addElementPart(new ElementPart(OTHER_NS, "NotInTheMessage", "Element"));

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, configuration, MESSAGE_ID));
    }

    /**
     * A configured header that the message carries must be covered by the verified signature.
     */
    @Test
    void configuredHeaderThatTheMessageCarriesUnsignedIsRejected() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)));
        publishWss4jResults(message, signed, Collections.emptyList());
        SecurityProfileConfiguration configuration = signatureAndEncryptionConfiguration();
        configuration.getSignatureInSignedParts().addElementPart(new ElementPart(OTHER_NS, "Wrapper", "Element"));

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, configuration, MESSAGE_ID));

        assertTrue(exception.getMessage().contains("Required signature part not signed: {" + OTHER_NS + "}Wrapper"), "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * A configured header must be a SOAP header block: an element of that name nested elsewhere is rejected, since it
     * could be a signed header moved out of the place where it is read.
     */
    @Test
    void requiredPartPresentOnlyAsANestedElementIsRejected() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage);
        Element nestedRouting = (Element) envelopeOf(soapMessage).getElementsByTagNameNS(OTHER_NS, "Routing").item(0);
        List<WSDataRef> signed = Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage)), elementReference(nestedRouting));
        publishWss4jResults(message, signed, Collections.emptyList());
        SecurityProfileConfiguration configuration = signatureAndEncryptionConfiguration();
        configuration.getSignatureInSignedParts().addElementPart(new ElementPart(OTHER_NS, "Routing", "Element"));

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, configuration, MESSAGE_ID));

        assertTrue(exception.getMessage().contains("Required signature part is not a SOAP header block: {" + OTHER_NS + "}Routing"), "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void nothingIsRequiredWhenTheSecurityProfileNeitherSignsNorEncrypts() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(parse(ENVELOPE));
        SoapMessage message = cxfMessage(soapMessage, INJECTED_ATTACHMENT_ID);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, new SecurityProfileConfiguration(), MESSAGE_ID));
    }

    // --- assertions --------------------------------------------------------------------------------------------------

    private void assertRejected(SoapMessage message, String expectedMessage) {
        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains(expectedMessage), "Unexpected rejection reason: " + exception.getMessage());
    }

    // --- WSS4J results -----------------------------------------------------------------------------------------------

    /**
     * Publishes on the CXF message, the way {@code WSS4JInInterceptor} does, one verified signature covering the given
     * references and one decryption result with the given decrypted references.
     */
    private void publishWss4jResults(SoapMessage message, List<WSDataRef> signedReferences, List<WSDataRef> decryptedReferences) {
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_DATA_REF_URIS, signedReferences);
        WSSecurityEngineResult decryptionResult = new WSSecurityEngineResult(WSConstants.ENCR);
        decryptionResult.put(WSSecurityEngineResult.TAG_DATA_REF_URIS, decryptedReferences);

        Map<Integer, List<WSSecurityEngineResult>> actionResults = new HashMap<>();
        actionResults.put(WSConstants.SIGN, Collections.singletonList(signatureResult));
        actionResults.put(WSConstants.ENCR, Collections.singletonList(decryptionResult));
        WSHandlerResult handlerResult = new WSHandlerResult(null, Arrays.asList(signatureResult, decryptionResult), actionResults);
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
    }

    /**
     * Publishes on the CXF message one verified signature covering the given references and nothing else, as
     * {@code WSS4JInInterceptor} does for a message that is signed and not encrypted.
     */
    private void publishVerifiedSignature(SoapMessage message, List<WSDataRef> signedReferences) {
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_DATA_REF_URIS, signedReferences);

        Map<Integer, List<WSSecurityEngineResult>> actionResults = new HashMap<>();
        actionResults.put(WSConstants.SIGN, Collections.singletonList(signatureResult));
        WSHandlerResult handlerResult = new WSHandlerResult(null, Collections.singletonList(signatureResult), actionResults);
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
    }

    private WSDataRef elementReference(Element protectedElement) {
        WSDataRef dataReference = new WSDataRef();
        dataReference.setProtectedElement(protectedElement);
        return dataReference;
    }

    private WSDataRef attachmentReference(String encodedContentId) {
        WSDataRef dataReference = new WSDataRef();
        dataReference.setWsuId("cid:" + encodedContentId);
        dataReference.setAttachment(true);
        return dataReference;
    }

    // --- messages ----------------------------------------------------------------------------------------------------

    private SoapMessage cxfMessage(SOAPMessage soapMessage, String... attachmentIds) {
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setContent(SOAPMessage.class, soapMessage);
        List<Attachment> attachments = new ArrayList<>();
        for (String attachmentId : attachmentIds) {
            attachments.add(new AttachmentImpl(attachmentId));
        }
        message.setAttachments(attachments);
        return message;
    }

    /** The DOM envelope behind the SAAJ message: the document WSS4J works on. */
    private Element envelopeOf(SOAPMessage soapMessage) throws Exception {
        return (Element) DOMUtils.getDomElement(soapMessage.getSOAPPart().getEnvelope());
    }

    private Element messagingOf(SOAPMessage soapMessage) throws Exception {
        return (Element) envelopeOf(soapMessage).getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
    }

    private Element bodyOf(SOAPMessage soapMessage) throws Exception {
        return (Element) envelopeOf(soapMessage).getElementsByTagNameNS(SOAP_NS, "Body").item(0);
    }

    private SecurityProfileConfiguration signatureAndEncryptionConfiguration() {
        return signatureOnlyConfiguration()
                .encryptionEnabled(true)
                .encryptionInEncryptionParts(ENCRYPTION_PARTS);
    }

    /**
     * The configuration of a security profile whose encryption is disabled: it carries no encryption setting at all.
     */
    private SecurityProfileConfiguration signatureOnlyConfiguration() {
        MessageSecurityParts signatureParts = new MessageSecurityParts();
        signatureParts.setAttachmentsRequired(true);
        signatureParts.addElementPart(new ElementPart(SOAP_NS, "Body", "Element"));
        signatureParts.addElementPart(new ElementPart(EBMS_NS, "Messaging", "Element"));
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(SIGNATURE_PARTS)
                .signatureInSignedParts(signatureParts);
    }

    private SOAPMessage toSoapMessage(Document document) throws Exception {
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private Document loadEnvelope(String envelopeFile) throws Exception {
        String resource = "dataset/as4/security-findings/" + envelopeFile;
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + resource);
            }
            return newDocumentBuilderFactory().newDocumentBuilder().parse(inputStream);
        }
    }

    private Document parse(String xml) throws Exception {
        return newDocumentBuilderFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private DocumentBuilderFactory newDocumentBuilderFactory() {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory;
    }
}
