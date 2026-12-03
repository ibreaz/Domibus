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
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.junit.jupiter.api.Test;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link VerifiedSecurityPartsValidator} accepts SOAP 1.2 envelopes only.
 * <p>
 * AS4 messages are SOAP 1.2 messages, and the parts a security profile requires to be signed name the SOAP 1.2 body.
 * An envelope of another SOAP version is rejected whatever WSS4J verified in it.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityPartsValidatorSoapVersionTest {

    private static final String SOAP_12_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String SOAP_11_NS = "http://schemas.xmlsoap.org/soap/envelope/";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String SIGNATURE_PARTS = "{Element}{" + SOAP_12_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    private static final String MESSAGE_ID = "message-id";

    private static final String SOAP_12_ENVELOPE =
            "<s12:Envelope xmlns:s12=\"" + SOAP_12_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                    + "<s12:Header><eb:Messaging><eb:UserMessage/></eb:Messaging></s12:Header>"
                    + "<s12:Body/>"
                    + "</s12:Envelope>";

    /** A SOAP 1.1 envelope. */
    private static final String SOAP_11_ENVELOPE =
            "<s11:Envelope xmlns:s11=\"" + SOAP_11_NS + "\" xmlns:s12=\"" + SOAP_12_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                    + "<s11:Header><eb:Messaging><eb:UserMessage/></eb:Messaging></s11:Header>"
                    + "<s12:Body/>"
                    + "<s11:Body/>"
                    + "</s11:Envelope>";

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator = new VerifiedSecurityPartsValidator(
            new VerifiedSecurityResultsProvider(),
            new MessageSecurityPartsParser(),
            new MessageUtil(null, null, null, null, null, null, null, null));

    @Test
    void soap12EnvelopeWhoseHeaderAndBodyWereVerifiedIsAccepted() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(SOAP_12_ENVELOPE, SOAPConstants.SOAP_1_2_PROTOCOL);
        SoapMessage message = cxfMessageWithVerifiedSignatureOver(soapMessage);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));
    }

    /**
     * The verified signature covers the parts the security profile names: the envelope is rejected for its SOAP version
     * alone.
     */
    @Test
    void soap11EnvelopeIsRejectedWhateverWasVerifiedInIt() throws Exception {
        SOAPMessage soapMessage = toSoapMessage(SOAP_11_ENVELOPE, SOAPConstants.SOAP_1_1_PROTOCOL);
        SoapMessage message = cxfMessageWithVerifiedSignatureOver(soapMessage);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("not a SOAP 1.2 envelope"), "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * Builds the CXF message of the SOAP message and publishes on it, the way {@code WSS4JInInterceptor} does, one
     * verified signature.
     */
    private SoapMessage cxfMessageWithVerifiedSignatureOver(SOAPMessage soapMessage) throws Exception {
        Element envelope = (Element) DOMUtils.getDomElement(soapMessage.getSOAPPart().getEnvelope());
        Element messaging = (Element) envelope.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
        Element elementNamedLikeTheSoap12Body = DOMUtils.getFirstChildWithName(envelope, SOAP_12_NS, "Body");
        List<WSDataRef> signedReferences = Arrays.asList(elementReference(messaging), elementReference(elementNamedLikeTheSoap12Body));

        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_DATA_REF_URIS, signedReferences);
        Map<Integer, List<WSSecurityEngineResult>> actionResults = Map.of(WSConstants.SIGN, Collections.singletonList(signatureResult));
        WSHandlerResult handlerResult = new WSHandlerResult(null, Collections.singletonList(signatureResult), actionResults);

        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setContent(SOAPMessage.class, soapMessage);
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
        return message;
    }

    private WSDataRef elementReference(Element protectedElement) {
        WSDataRef dataReference = new WSDataRef();
        dataReference.setProtectedElement(protectedElement);
        return dataReference;
    }

    private SOAPMessage toSoapMessage(String envelope, String soapProtocol) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(envelope.getBytes(StandardCharsets.UTF_8)));

        SOAPMessage soapMessage = MessageFactory.newInstance(soapProtocol).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private SecurityProfileConfiguration signatureConfiguration() {
        MessageSecurityParts signatureParts = new MessageSecurityParts();
        signatureParts.setAttachmentsRequired(true);
        signatureParts.addElementPart(new ElementPart(SOAP_12_NS, "Body", "Element"));
        signatureParts.addElementPart(new ElementPart(EBMS_NS, "Messaging", "Element"));
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(SIGNATURE_PARTS)
                .signatureInSignedParts(signatureParts);
    }
}
