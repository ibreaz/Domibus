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
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link VerifiedSecurityPartsValidator} does not reject an ebMS error returned as a response for not being
 * secured, and that this holds for such errors only.
 * <p>
 * An ebMS error does not have to be signed. An error received as the response to a request and for which WSS4J verified
 * no signature, whether it comes as an error signal or as a SOAP fault, has no signed or encrypted parts to validate.
 * Any other message without a verified signature is rejected: an error bundled with a user message, a receipt or a pull
 * request, an error carrying an element that could be read as one of these, and any error received as a request. A
 * signed error must have its signature cover the configured parts like any other message.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityPartsValidatorUnsecuredErrorTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String SIGNATURE_PARTS = "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    // the SOAP body is encrypted as well, so that an error which is not encrypted fails the check on encrypted parts
    private static final String ENCRYPTION_PARTS = "{}cid:Attachments;{Content}{" + SOAP_NS + "}Body;";
    private static final String MESSAGE_ID = "message-id";

    private static final String ERROR_SIGNAL = "<eb:SignalMessage><eb:MessageInfo/><eb:Error errorCode=\"EBMS:0101\"/></eb:SignalMessage>";
    private static final String RECEIPT_SIGNAL = "<eb:SignalMessage><eb:MessageInfo/><eb:Receipt/></eb:SignalMessage>";
    private static final String PULL_REQUEST_SIGNAL = "<eb:SignalMessage><eb:MessageInfo/><eb:PullRequest/></eb:SignalMessage>";
    private static final String USER_MESSAGE = "<eb:UserMessage/>";
    private static final String SOAP_FAULT = "<soap:Fault><soap:Code><soap:Value>soap:Sender</soap:Value></soap:Code>"
            + "<soap:Reason><soap:Text xml:lang=\"en\">error</soap:Text></soap:Reason></soap:Fault>";

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator = new VerifiedSecurityPartsValidator(
            new VerifiedSecurityResultsProvider(),
            new MessageSecurityPartsParser(),
            new MessageUtil(null, null, null, null, null, null, null, null));

    @Test
    void unsecuredErrorSignalReceivedAsAResponseIsLetThrough() throws Exception {
        SoapMessage message = cxfMessage(envelope(ERROR_SIGNAL, ""), true);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
    }

    /**
     * An error received as a request, for instance on the callback address, must be signed: its sender has to be
     * authenticated before anything is done with it.
     */
    @Test
    void unsecuredErrorSignalReceivedAsARequestIsRejected() throws Exception {
        SoapMessage message = cxfMessage(envelope(ERROR_SIGNAL, ""), false);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("The message is not signed"), "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void unsecuredHeaderWithSeveralErrorSignalsIsLetThrough() throws Exception {
        SoapMessage message = cxfMessage(envelope(ERROR_SIGNAL + ERROR_SIGNAL, ""), true);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
    }

    /**
     * The way Domibus reports an error on the back channel: the error signal in the header and a SOAP fault in the
     * body, without WS-Security. The body is not encrypted although the security profile encrypts it.
     */
    @Test
    void unsecuredErrorReturnedAsASoapFaultIsLetThrough() throws Exception {
        SoapMessage message = cxfMessage(envelope(ERROR_SIGNAL, SOAP_FAULT), true);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("headersThatAreNotOnlyAnError")
    void unsecuredMessageThatIsNotOnlyAnErrorIsRejected(String description, String messagingContent) throws Exception {
        SoapMessage message = cxfMessage(envelope(messagingContent, ""), true);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("The message is not signed"), "Unexpected rejection reason: " + exception.getMessage());
    }

    static Stream<Arguments> headersThatAreNotOnlyAnError() {
        return Stream.of(
                Arguments.of("user message", USER_MESSAGE),
                Arguments.of("receipt", RECEIPT_SIGNAL),
                Arguments.of("pull request", PULL_REQUEST_SIGNAL),
                Arguments.of("error and receipt in the same signal", "<eb:SignalMessage><eb:MessageInfo/><eb:Receipt/><eb:Error/></eb:SignalMessage>"),
                Arguments.of("error and pull request in the same signal", "<eb:SignalMessage><eb:MessageInfo/><eb:PullRequest/><eb:Error/></eb:SignalMessage>"),
                Arguments.of("error signal followed by a receipt signal", ERROR_SIGNAL + RECEIPT_SIGNAL),
                Arguments.of("receipt signal followed by an error signal", RECEIPT_SIGNAL + ERROR_SIGNAL),
                Arguments.of("error signal with a user message", ERROR_SIGNAL + USER_MESSAGE),
                Arguments.of("error nested in a receipt", "<eb:SignalMessage><eb:MessageInfo/><eb:Receipt><eb:Error/></eb:Receipt></eb:SignalMessage>"),
                Arguments.of("signal without an error", "<eb:SignalMessage><eb:MessageInfo/></eb:SignalMessage>"),
                Arguments.of("empty header", ""),
                // a receipt of another namespace would be read as the receipt, by local name
                Arguments.of("error with a receipt of another namespace", "<eb:SignalMessage><eb:MessageInfo/><eb:Error/><other:Receipt xmlns:other=\"urn:other\"><eb:UserMessage/></other:Receipt></eb:SignalMessage>"),
                Arguments.of("error with an extension element", "<eb:SignalMessage><eb:MessageInfo/><eb:Error/><other:Extension xmlns:other=\"urn:other\"/></eb:SignalMessage>")
        );
    }

    /**
     * A SOAP fault is let through only as the response to a request: one received as a request is not an error
     * response, and its user message must be signed.
     */
    @Test
    void unsecuredSoapFaultReceivedAsARequestIsRejected() throws Exception {
        SoapMessage message = cxfMessage(envelope(USER_MESSAGE, SOAP_FAULT), false);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureAndEncryptionConfiguration(), MESSAGE_ID));

        assertTrue(exception.getMessage().contains("The message is not signed"), "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * Being an error does not excuse a signature that leaves the ebMS header out: the signer then vouches for nothing.
     */
    @Test
    void signedErrorSignalWhoseSignatureDoesNotCoverTheHeaderIsRejected() throws Exception {
        SOAPMessage soapMessage = envelope(ERROR_SIGNAL, "");
        SoapMessage message = cxfMessage(soapMessage, true);
        publishVerifiedSignature(message, Collections.singletonList(elementReference(bodyOf(soapMessage))));

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("Required signature part not signed: {" + EBMS_NS + "}Messaging"),
                "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void signedErrorSignalWhoseSignatureCoversTheConfiguredPartsIsAccepted() throws Exception {
        SOAPMessage soapMessage = envelope(ERROR_SIGNAL, "");
        SoapMessage message = cxfMessage(soapMessage, true);
        publishVerifiedSignature(message, Arrays.asList(elementReference(messagingOf(soapMessage)), elementReference(bodyOf(soapMessage))));

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));
    }

    // --- WSS4J results -----------------------------------------------------------------------------------------------

    /**
     * Publishes on the CXF message, the way {@code WSS4JInInterceptor} does, one verified signature covering the given
     * references.
     */
    private void publishVerifiedSignature(SoapMessage message, List<WSDataRef> signedReferences) {
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_DATA_REF_URIS, signedReferences);
        Map<Integer, List<WSSecurityEngineResult>> actionResults = Collections.singletonMap(WSConstants.SIGN, Collections.singletonList(signatureResult));
        WSHandlerResult handlerResult = new WSHandlerResult(null, Collections.singletonList(signatureResult), actionResults);
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
    }

    private WSDataRef elementReference(Element protectedElement) {
        WSDataRef dataReference = new WSDataRef();
        dataReference.setProtectedElement(protectedElement);
        return dataReference;
    }

    // --- messages ----------------------------------------------------------------------------------------------------

    /**
     * Builds a CXF message on which WSS4J published no result, as for a message without WS-Security.
     */
    private SoapMessage cxfMessage(SOAPMessage soapMessage, boolean receivedAsAResponse) {
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setContent(SOAPMessage.class, soapMessage);
        if (receivedAsAResponse) {
            message.put(Message.REQUESTOR_ROLE, Boolean.TRUE);
        }
        return message;
    }

    private SOAPMessage envelope(String messagingContent, String bodyContent) throws Exception {
        String xml = "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<soap:Header><eb:Messaging>" + messagingContent + "</eb:Messaging></soap:Header>"
                + "<soap:Body>" + bodyContent + "</soap:Body>"
                + "</soap:Envelope>";
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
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

    private SecurityProfileConfiguration signatureConfiguration() {
        MessageSecurityParts signatureParts = new MessageSecurityParts();
        signatureParts.setAttachmentsRequired(true);
        signatureParts.addElementPart(new ElementPart(SOAP_NS, "Body", "Element"));
        signatureParts.addElementPart(new ElementPart(EBMS_NS, "Messaging", "Element"));
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(SIGNATURE_PARTS)
                .signatureInSignedParts(signatureParts);
    }

    private SecurityProfileConfiguration signatureAndEncryptionConfiguration() {
        return signatureConfiguration()
                .encryptionEnabled(true)
                .encryptionInEncryptionParts(ENCRYPTION_PARTS);
    }
}
