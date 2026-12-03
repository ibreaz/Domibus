package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.interceptor.VerifiedSecurityResultsProvider;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.test.common.PKIUtil;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for security finding F1, driving the real WSS4J library (the version Domibus ships) for signing and
 * verification, plus Domibus's real {@link VerifiedSecurityPartsValidator}.
 * <p>
 * The envelopes are genuinely signed and then rearranged, so that WSS4J still reports a valid signature. The validator
 * runs after WSS4J and rejects them:
 * <ul>
 *   <li>an envelope with a second {@code eb:Messaging}, in any layout, because only one is allowed;</li>
 *   <li>an {@code eb:Messaging} that is not a SOAP header block;</li>
 *   <li>a single header block that the verified signature does not cover, and likewise the body;</li>
 *   <li>a message with two verified signatures, or with none when a signature is required.</li>
 * </ul>
 * The genuine message is accepted, and so is an unsecured SOAP fault received as a response, which WSS4J also lets
 * through and which is never accepted as a receipt.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityPartsValidatorF1EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String WRAPPER_NS = "urn:attacker:wrapper";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    private static final String C14N_EXCLUSIVE = "http://www.w3.org/2001/10/xml-exc-c14n#";

    private static final String SIGNATURE_PARTS = "{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    private static final String KEY_ALIAS = "blue_gw_signer";
    private static final String SECOND_KEY_ALIAS = "another_signer";
    private static final String KEY_PASSWORD = "test123";
    private static final String MESSAGE_ID = "message-id";

    private static final WSEncryptionPart MESSAGING_PART = new WSEncryptionPart("Messaging", EBMS_NS, "Element");
    private static final WSEncryptionPart BODY_PART = new WSEncryptionPart("Body", SOAP_NS, "Element");

    private final PKIUtil pkiUtil = new PKIUtil();

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator = new VerifiedSecurityPartsValidator(
            new VerifiedSecurityResultsProvider(),
            new MessageSecurityPartsParser(),
            new MessageUtil(null, null, null, null, null, null, null, null));

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @Test
    void genuineMessageIsAccepted() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART, BODY_PART));

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));
    }

    /**
     * First layout of two {@code eb:Messaging} elements.
     */
    @Test
    void forgedHeaderFirstAndSignedOriginalMovedAside_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART, BODY_PART));
        Element header = headerOf(signed);
        Element original = messagingOf(signed);
        Element forged = forgedCopyOf(original);
        Element wrapper = signed.createElementNS(WRAPPER_NS, "extra:Wrapper");
        header.insertBefore(forged, header.getFirstChild());
        header.appendChild(wrapper);
        wrapper.appendChild(original);

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "more than one eb:Messaging");
    }

    /**
     * Second layout of two {@code eb:Messaging} elements.
     */
    @Test
    void forgedHeaderPrependedBeforeTheSignedOriginal_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART, BODY_PART));
        Element header = headerOf(signed);
        header.insertBefore(forgedCopyOf(messagingOf(signed)), header.getFirstChild());

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "more than one eb:Messaging");
    }

    /**
     * Third layout of two {@code eb:Messaging} elements.
     */
    @Test
    void forgedHeaderWrappedBeforeTheUntouchedSignedOriginal_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART, BODY_PART));
        Element header = headerOf(signed);
        Element wrapper = signed.createElementNS(WRAPPER_NS, "extra:Wrapper");
        wrapper.appendChild(forgedCopyOf(messagingOf(signed)));
        header.insertBefore(wrapper, header.getFirstChild());

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "more than one eb:Messaging");
    }

    /**
     * A single, genuinely signed header that is not a SOAP header block: it sits inside another header element.
     */
    @Test
    void signedHeaderNestedInAnotherElement_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART, BODY_PART));
        Element wrapper = signed.createElementNS(WRAPPER_NS, "extra:Wrapper");
        headerOf(signed).appendChild(wrapper);
        wrapper.appendChild(messagingOf(signed));

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "not a SOAP header block");
    }

    /**
     * The signature is valid but does not cover the header: only the body is signed.
     */
    @Test
    void headerNotCoveredByTheVerifiedSignature_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(BODY_PART));

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0103, "Required signature part not signed");
    }

    /**
     * The signature is valid but does not cover the body: only the header is signed.
     */
    @Test
    void bodyNotCoveredByTheVerifiedSignature_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART));

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0103, "Required signature part not signed");
    }

    /**
     * Two valid signatures that together cover everything: one signs the header, another one the body. The parts must
     * all be covered by one signature, the one the sender is identified with.
     */
    @Test
    void partsCoveredByTwoDifferentSignatures_isRejected() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto, List.of(MESSAGING_PART));
        addSignature(signed, crypto, SECOND_KEY_ALIAS, List.of(BODY_PART));

        SoapMessage message = verifyWithWss4j(signed, crypto);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0103, "more than one signature");
    }

    @Test
    void unsignedMessageIsRejectedWhenASignatureIsRequired() throws Exception {
        SoapMessage message = toCxfMessage(toSoapMessage(buildUnsignedDocument(false)), null);

        assertRejected(message, ErrorCode.EbMS3ErrorCode.EBMS_0103, "The message is not signed");
    }

    /**
     * WSS4J lets an unsecured SOAP fault through when it is the response to a request; the validator does the same.
     */
    @Test
    void unsecuredSoapFaultReceivedAsAResponse_isLetThrough() throws Exception {
        SoapMessage message = toCxfMessage(toSoapMessage(buildUnsignedDocument(true)), null);
        message.put(Message.REQUESTOR_ROLE, Boolean.TRUE);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));
    }

    // --- assertions --------------------------------------------------------------------------------------------------

    private void assertRejected(SoapMessage message, ErrorCode.EbMS3ErrorCode expectedErrorCode, String expectedMessage) {
        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(message, signatureConfiguration(), MESSAGE_ID));
        assertEquals(expectedErrorCode, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains(expectedMessage), "Unexpected rejection reason: " + exception.getMessage());
    }

    // --- message building --------------------------------------------------------------------------------------------

    /**
     * Builds an AS4-like envelope and signs the given parts of it.
     */
    private Document buildSignedDocument(Crypto crypto, List<WSEncryptionPart> signedParts) throws Exception {
        Document document = buildUnsignedDocument(false);
        addSignature(document, crypto, KEY_ALIAS, signedParts);
        return document;
    }

    /**
     * Builds the envelope by parsing XML, as a received message is: its namespace declarations are then real attributes,
     * so the signature made on it still verifies once the envelope has been copied into a SAAJ message.
     */
    private Document buildUnsignedDocument(boolean withSoapFault) throws Exception {
        String soapFault = "";
        if (withSoapFault) {
            soapFault = "<soap:Fault>"
                    + "<soap:Code><soap:Value>soap:Receiver</soap:Value></soap:Code>"
                    + "<soap:Reason><soap:Text xml:lang=\"en\">failure</soap:Text></soap:Reason>"
                    + "</soap:Fault>";
        }
        String envelopeXml = "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\" xmlns:wsu=\"" + WSU_NS + "\">"
                + "<soap:Header>"
                + "<eb:Messaging wsu:Id=\"original-messaging\">"
                + "<eb:UserMessage><eb:FinalRecipient>original</eb:FinalRecipient></eb:UserMessage>"
                + "</eb:Messaging>"
                + "</soap:Header>"
                + "<soap:Body wsu:Id=\"the-body\">" + soapFault + "</soap:Body>"
                + "</soap:Envelope>";

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(envelopeXml.getBytes(StandardCharsets.UTF_8)));
        messagingOf(document).setIdAttributeNS(WSU_NS, "Id", true);
        Element body = (Element) document.getElementsByTagNameNS(SOAP_NS, "Body").item(0);
        body.setIdAttributeNS(WSU_NS, "Id", true);
        return document;
    }

    private void addSignature(Document document, Crypto crypto, String signerAlias, List<WSEncryptionPart> signedParts) throws Exception {
        WSSecHeader secHeader = new WSSecHeader(document);
        secHeader.insertSecurityHeader();

        WSSecSignature signature = new WSSecSignature(secHeader);
        signature.setUserInfo(signerAlias, KEY_PASSWORD);
        signature.setKeyIdentifierType(WSConstants.BST_DIRECT_REFERENCE);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.setSigCanonicalization(C14N_EXCLUSIVE);
        signature.getParts().addAll(signedParts);
        signature.build(crypto);
    }

    /**
     * A copy of the signed header with another id and another final recipient.
     */
    private Element forgedCopyOf(Element originalMessaging) {
        Element forged = (Element) originalMessaging.cloneNode(true);
        forged.setAttributeNS(WSU_NS, "wsu:Id", "forged-messaging");
        forged.getElementsByTagNameNS(EBMS_NS, "FinalRecipient").item(0).setTextContent("attacker");
        return forged;
    }

    private Element headerOf(Document document) {
        return (Element) document.getElementsByTagNameNS(SOAP_NS, "Header").item(0);
    }

    private Element messagingOf(Document document) {
        return (Element) document.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
    }

    // --- verification ------------------------------------------------------------------------------------------------

    /**
     * Receives the envelope the way CXF does: it becomes a SAAJ message, WSS4J verifies the DOM behind that message,
     * and its results are published on the CXF message.
     */
    private SoapMessage verifyWithWss4j(Document document, Crypto crypto) throws Exception {
        SOAPMessage soapMessage = toSoapMessage(document);
        Element soapEnvelope = (Element) DOMUtils.getDomElement(soapMessage.getSOAPPart().getEnvelope());

        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setSigVerCrypto(crypto);
        WSHandlerResult handlerResult = engine.processSecurityHeader(soapEnvelope.getOwnerDocument(), requestData);

        return toCxfMessage(soapMessage, handlerResult);
    }

    private SOAPMessage toSoapMessage(Document document) throws Exception {
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private SoapMessage toCxfMessage(SOAPMessage soapMessage, WSHandlerResult handlerResult) {
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setContent(SOAPMessage.class, soapMessage);
        if (handlerResult != null) {
            message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
        }
        return message;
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

    // --- crypto ------------------------------------------------------------------------------------------------------

    private Crypto buildCrypto() throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        KeyPair keyPair = PKIUtil.generateKeyPair();
        X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(42), "CN=" + KEY_ALIAS, notBefore, notAfter, keyPair);
        KeyPair secondKeyPair = PKIUtil.generateKeyPair();
        X509Certificate secondCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(43), "CN=" + SECOND_KEY_ALIAS, notBefore, notAfter, secondKeyPair);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(KEY_ALIAS, keyPair.getPrivate(), KEY_PASSWORD.toCharArray(), new Certificate[]{certificate});
        keyStore.setKeyEntry(SECOND_KEY_ALIAS, secondKeyPair.getPrivate(), KEY_PASSWORD.toCharArray(), new Certificate[]{secondCertificate});

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(keyStore);
        return merlin;
    }
}
